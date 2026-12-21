package visao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.net.InetAddress;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import util.Conexao;

/**
 * Menu principal do sistema.
 *
 * Regras de acesso:
 *  - Perfil 1 (Administrador): acessa tudo direto.
 *  - Demais perfis: itens marcados [Admin] exigem a senha de um administrador.
 */
public class TelaMenuPrincipal extends JFrame implements financeiro.TelaPrincipal {

    // =========================================================================
    // PALETA E FONTES
    // =========================================================================
    private static final Color AZUL_ESCURO   = new Color(10, 42, 74);
    private static final Color AZUL          = new Color(24, 76, 120);
    private static final Color VERDE         = new Color(28, 122, 88);
    private static final Color ROXO          = new Color(96, 72, 150);
    private static final Color CINZA         = new Color(84, 98, 116);
    private static final Color LARANJA       = new Color(214, 96, 20);
    private static final Color FUNDO         = new Color(242, 245, 249);
    private static final Color BORDA         = new Color(214, 221, 230);
    private static final Color TEXTO         = new Color(30, 38, 50);
    private static final Color TEXTO_SUAVE   = new Color(100, 112, 128);

    private static final String FONTE = "Segoe UI";

    private final JLabel lblRelogio = new JLabel();

    /** Tela de Vendas aberta na aba "Vendas / PDV" (para receber orçamentos convertidos). */
    private SistemaVendasSAPExtendido telaVendasAberta;
    private final List<JPanel> gradesCartoes = new ArrayList<>();

    // Área de trabalho: cada programa abre em uma aba desta mesma janela
    private static final String ABA_INICIO = "Início";
    private final JTabbedPane abas = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    // Para cada aba aberta: o que fazer quando o usuário clicar no × da aba
    private final java.util.Map<Component, Runnable> fechamentoDasAbas = new java.util.HashMap<>();

    public TelaMenuPrincipal() {
        setTitle("Sistema ERP AGGM SD - Menu Principal  -  NewSystem " + util.Versao.texto());
        LogoSistema.aplicarIcone(this);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                confirmarSaida();
            }
        });

        setMinimumSize(new Dimension(1000, 640));
        setSize(1280, 760);
        setLocationRelativeTo(null);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setLayout(new BorderLayout());

        setJMenuBar(criarBarraMenu());
        add(criarPainelTopo(), BorderLayout.NORTH);
        add(criarAreaTrabalho(), BorderLayout.CENTER);
        add(criarBarraStatus(), BorderLayout.SOUTH);

        iniciarRelogio();

        // Troca a janela antiga "Emitir Documento" pela tela moderna (F9/F10/F11/F1)
        SeletorDocumentoVenda.instalarSubstituicaoAutomatica();

        // Ao entrar no sistema já abre a Tela de Vendas / PDV (a aba Início continua ao lado)
        SwingUtilities.invokeLater(() -> {
            try {
                abrirTelaVendas(false);
                // 1.9.8: já deixa o cursor na pesquisa de produtos do PDV (tenta de novo quando a janela termina de abrir)
                for (int atraso : new int[]{300, 1000}) {
                    javax.swing.Timer tf = new javax.swing.Timer(atraso, ev -> {
                        java.awt.Component dono = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                        boolean digitandoEmOutroLugar = dono instanceof javax.swing.text.JTextComponent
                                && telaVendasAberta != null && !javax.swing.SwingUtilities.isDescendingFrom(dono, telaVendasAberta.getContentPane());
                        if (telaVendasAberta != null && !digitandoEmOutroLugar) telaVendasAberta.focarPesquisaProduto();
                    });
                    tf.setRepeats(false);
                    tf.start();
                }
            } catch (Exception ex) {
                System.err.println("[Menu] Não foi possível abrir a Tela de Vendas: " + ex.getMessage());
            }
            // Dema se apresenta na primeira vez (por usuário do Windows)
            javax.swing.Timer t = new javax.swing.Timer(1500, ev -> ajuda.Ajuda.apresentar(this, true));
            t.setRepeats(false);
            t.start();
            // Atualização: "O que mudou" (se acabou de atualizar) e procura versão nova no GitHub
            // Ícone "NewSystem x.y.z" na Área de Trabalho (cria / troca quando muda a versão)
            atualizacao.AtalhoDesktop.garantirAoEntrar();
            javax.swing.Timer tAtu = new javax.swing.Timer(3000, ev -> atualizacao.Atualizador.aoEntrar(this));
            tAtu.setRepeats(false);
            tAtu.start();
        });

        // Ficha Kardex: cria a tabela estoque_movimento (e as travas contra exclusão) ao abrir o sistema
        new Thread(estoque.Kardex::garantirEstrutura, "kardex-estrutura").start();
        // App de Vendas (celular): sobe o agente se estiver marcado "iniciar com o sistema"
        agente.AgenteVendas.iniciarSeConfigurado();
        // Agente de Sequencia das Notas: confere numeros pulados / notas PENDENTE de tempos em tempos
        numeracao.AgenteSequencia.iniciarSeConfigurado();
        // Agente de Integracao: vendas + produtos novos/alterados para o servidor externo (se ligado)
        integracao.AgenteIntegracao.iniciarSeConfigurado();
        // 1.12.0: envio dos arquivos fiscais do mes ao Responsavel fiscal (1o dia util; so um computador envia)
        fiscal.EnvioContador.iniciarAoEntrar(this);
        // Devolução / troca: tabelas devolucao, devolucao_item e credito_troca
        new Thread(() -> {
            try { devolucao.DevolucaoRepository.garantirEstrutura(); }
            catch (Exception ex) { System.err.println("[Devolucao] estrutura: " + ex.getMessage()); }
        }, "devolucao-estrutura").start();
    }

    // =========================================================================
    // SESSÃO
    // =========================================================================
    private boolean usuarioEhAdmin() {
        return SessaoUsuario.getInstancia().getPerfilAcesso() == 1;
    }

    private String usuarioLogado() {
        String u = SessaoUsuario.getInstancia().getUsuario();
        return (u == null || u.trim().isEmpty()) ? "DESCONHECIDO" : u;
    }

    // =========================================================================
    // CONTROLE DE ACESSO (uma única regra para todas as opções [Admin])
    // =========================================================================
    /**
     * Administrador: executa direto.
     * Outros perfis: lista os administradores da tabela usuario, o operador seleciona
     * um deles e o administrador digita a própria senha (AutorizacaoAdmin).
     * A ação recebe o nome do administrador responsável (o logado ou o autorizador).
     */
    private void executarComAutorizacaoAdmin(String recurso, Consumer<String> acao) {
        if (usuarioEhAdmin()) {
            acao.accept(usuarioLogado());
            return;
        }
        String admin = AutorizacaoAdmin.solicitar(this, recurso, "Acesso restrito: " + recurso);
        if (admin != null) acao.accept(admin);
    }

    private void executarRelatorioComAutenticacao(String codigoTransacao, String nomeRelatorio) {
        executarComAutorizacaoAdmin("Relatório " + codigoTransacao + " - " + nomeRelatorio,
                admin -> abrirRelatorio(codigoTransacao, nomeRelatorio));
    }

    /** Contas / chaves PIX (credenciais da API Bradesco): exige administrador. */
    private void acionarManutencaoPix() {
        executarComAutorizacaoAdmin("Contas PIX / QR Code",
                admin -> abrirEmAba("Contas PIX", () -> new pix.TelaManutencaoPix(admin)));
    }

    private void acionarCadastroProduto() {
        executarComAutorizacaoAdmin("Cadastro de Produtos (F3)",
                admin -> abrirTelaCadastroProduto());
    }

    /** Entrada de NF-e aberta (para receber as notas do módulo Notas da SEFAZ). */
    private entrada.ModuloEntradaNF entradaAberta;

    /** Entrada de NF-e (XML / PDF): atualiza estoque e custo, por isso exige administrador. */
    private void acionarEntradaNotas() {
        executarComAutorizacaoAdmin("Entrada de Notas Fiscais (F4)",
                admin -> abrirJanelaEntrada());
    }

    /**
     * Entrada de NF-e em janela própria, maximizada (usa toda a resolução).
     * Se já estiver aberta, apenas traz para a frente.
     */
    private entrada.ModuloEntradaNF abrirJanelaEntrada() {
        if (entradaAberta == null || !entradaAberta.isDisplayable()) {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            try {
                entradaAberta = new entrada.ModuloEntradaNF();
            } catch (Exception e) {
                mostrarErroAbertura("Entrada de NF-e", e);
                return null;
            } finally {
                setCursor(Cursor.getDefaultCursor());
            }
            entradaAberta.setVisible(true);
        } else {
            if ((entradaAberta.getExtendedState() & java.awt.Frame.ICONIFIED) != 0) {
                entradaAberta.setExtendedState(java.awt.Frame.MAXIMIZED_BOTH);
            }
            entradaAberta.setVisible(true);
        }
        entradaAberta.toFront();
        entradaAberta.requestFocus();
        return entradaAberta;
    }

    /**
     * Notas da SEFAZ: consulta, com o certificado digital, as NF-e emitidas para o CNPJ da loja
     * e integra na Entrada de NF-e. Exige administrador.
     */
    private void acionarNotasSefaz() {
        executarComAutorizacaoAdmin("Notas da SEFAZ (NF-e emitidas para a loja)",
                admin -> abrirEmAba("Notas da SEFAZ",
                        () -> new entrada.ModuloNotasSefaz(usuarioLogado(), admin, this::integrarNotaSefazNaEntrada)));
    }

    /**
     * Recebe o XML vindo do módulo Notas da SEFAZ e abre na Entrada de NF-e (aba já aberta ou nova).
     * O administrador já autorizou ao abrir Notas da SEFAZ; nada entra no estoque até INCLUIR NOTA.
     */
    private void integrarNotaSefazNaEntrada(java.io.File xml) {
        entrada.ModuloEntradaNF janela = abrirJanelaEntrada();
        if (janela != null) janela.importarXml(xml);
    }

    /** Consulta / edição dos produtos no MSSQL e gravação no MySQL: altera dados, por isso exige administrador. */
    private void acionarConsultaProdutosMSSQL() {
        executarComAutorizacaoAdmin("Consulta de Produtos MSSQL",
                admin -> abrirEmAba("Produtos MSSQL", ConsultaProdutosMSSQL::new));
    }

    private void acionarCadastroUsuarios() {
        executarComAutorizacaoAdmin("Cadastro de Usuários",
                admin -> abrirTelaCadastroUsuarios(admin));
    }

    private void acionarCadastroEmpresas() {
        executarComAutorizacaoAdmin("Cadastro de Empresas / Filiais",
                admin -> abrirEmAba("Empresas", () -> ManutencaoEmpresa.criarComAdministrador(this, admin)));
    }

    /** Chave de emissão / emitente.properties deste cliente: exige administrador. */
    private void acionarConfiguracaoEmitente() {
        executarComAutorizacaoAdmin("Configuração Fiscal do Emitente",
                admin -> fiscal.TelaConfiguracaoEmitente.abrir(this));
    }

    /**
     * Impressora térmica (módulo termica). Depois de configurada, oferece mandar o cupom NFC-e
     * para ela (Impressão NFC-e = ESCPOS no emitente.properties).
     */
    private void abrirConfiguracaoTermica() {
        termica.TelaConfiguracaoTermica.abrir(this);
        if (!termica.ImpressoraTermica.configurada()) return;
        try {
            fiscal.ConfigFiscal.carregar();
            if (fiscal.ArquivoEmitente.localizar() == null || "ESCPOS".equals(fiscal.ConfigFiscal.IMPRESSAO_NFCE)) return;
            int op = JOptionPane.showConfirmDialog(this,
                    "Imprimir também o cupom NFC-e nesta impressora térmica?\n"
                            + "(hoje a impressão da NFC-e está como " + fiscal.ConfigFiscal.IMPRESSAO_NFCE + ")",
                    "Impressora térmica", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            java.util.Map<String, String> v = new java.util.LinkedHashMap<>();
            v.put("IMPRESSAO_NFCE", "ESCPOS");
            fiscal.ArquivoEmitente.gravar(v);
            fiscal.ConfigFiscal.recarregar();
            JOptionPane.showMessageDialog(this, "Pronto: o cupom NFC-e passa a sair na impressora térmica.",
                    "Impressora térmica", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable ex) {
            System.err.println("[Termica] Nao foi possivel ajustar a impressao da NFC-e: " + ex.getMessage());
        }
    }

    // =========================================================================
    // BARRA DE MENUS
    // =========================================================================
    private JMenuBar criarBarraMenu() {
        JMenuBar menuBar = new JMenuBar();

        // ---- Vendas ----
        JMenu menuVendas = menu("Vendas (SD)", KeyEvent.VK_V);
        menuVendas.add(item("Tela de Vendas / PDV", KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0),
                e -> { if (atalhoLiberado()) abrirTelaVendas(false); }));
        menuVendas.add(item("Monitor de Terminais / Pré-Venda (Tempo Real)", null,
                e -> abrirMonitorTempoReal()));
        menuVendas.add(item("Reimprimir NFC-e (2ª via)", KeyStroke.getKeyStroke(KeyEvent.VK_R, InputEvent.CTRL_DOWN_MASK),
                e -> TelaReimpressaoNfce.abrir(TelaMenuPrincipal.this)));
        menuVendas.add(item("Consulta de Notas Fiscais (NF-e 55 / NFC-e 65 / NFS-e serviço)", null,
                e -> nfse.TelaNotasFiscais.abrir(TelaMenuPrincipal.this)));
        menuVendas.add(item("Ferramentas SEFAZ (status, consulta, cancelamento, inutilização)", null,
                e -> executarComAutorizacaoAdmin("Ferramentas SEFAZ",
                        admin -> fiscal.TelaFerramentasSefaz.abrir(TelaMenuPrincipal.this))));
        menuVendas.add(item("Orçamentos", KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK),
                e -> abrirOrcamentos()));
        menuVendas.addSeparator();
        menuVendas.add(item("Módulo Faturamento (NF-e dos pedidos do crediário)",
                KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK),
                e -> abrirModuloFaturamento()));
        menuVendas.add(item("Cancelamento de NF-e / NFC-e na SEFAZ (senha de administrador)", null,
                e -> abrirCancelamentoNota()));
        menuVendas.add(item("Carta de Correção Eletrônica - CC-e da NF-e (senha de administrador)", null,
                e -> abrirCartaCorrecao()));
        menuVendas.add(item("Cancelamento de Pedido de Venda (2 senhas de administrador)", null,
                e -> abrirCancelamentoPedido()));
        menuVendas.add(item("Devolução / Troca de Produtos (crédito para o cliente)", null,
                e -> abrirDevolucao()));
        menuVendas.addSeparator();
        menuVendas.add(item("Pedido A4 / Ordem de Entrega (PDF)",
                KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.CTRL_DOWN_MASK),
                e -> PedidoA4.emitirPerguntandoPedido(TelaMenuPrincipal.this, usuarioLogado())));
        // 1.31.1: entregas e retiradas marcadas no "Entregar" (tela Emitir Documento), num calendario
        menuVendas.add(item("Agenda de Entregas (calendário de entrega / retirada dos pedidos)", null,
                e -> abrirEmAba("Agenda de Entregas", () -> new TelaAgendaEntregas(usuarioLogado()))));
        menuVendas.addSeparator();
        menuVendas.add(item("Sair do Sistema", KeyStroke.getKeyStroke(KeyEvent.VK_Q, InputEvent.CTRL_DOWN_MASK),
                e -> confirmarSaida()));

        // ---- Cadastros ----
        JMenu menuCadastros = menu("Cadastros", KeyEvent.VK_C);
        menuCadastros.add(item("Clientes", KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0),
                e -> { if (atalhoLiberado()) abrirTelaVendas(true); }));
        menuCadastros.add(item("Clientes - Cadastro com Consultas (Receita / SEFAZ / Sintegra / IBGE)",
                KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                e -> abrirEmAba("Cadastro de Clientes", cliente.TelaCadastroCliente::new)));
        menuCadastros.add(item("Fornecedores (Receita / CEP)", null,
                e -> abrirEmAba("Fornecedores", cadastro.TelaFornecedores::new)));
        menuCadastros.add(item("Produtos  [Admin]", KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0),
                e -> { if (atalhoLiberado()) acionarCadastroProduto(); }));
        menuCadastros.addSeparator();
        menuCadastros.add(item("Usuários  [Admin]", KeyStroke.getKeyStroke(KeyEvent.VK_U, InputEvent.CTRL_DOWN_MASK),
                e -> acionarCadastroUsuarios()));
        menuCadastros.add(item("Empresas / Filiais  [Admin]", KeyStroke.getKeyStroke(KeyEvent.VK_E, InputEvent.CTRL_DOWN_MASK),
                e -> acionarCadastroEmpresas()));
        menuCadastros.add(item("Configuração Fiscal do Emitente (chave NFC-e / NF-e)  [Admin]", null,
                e -> acionarConfiguracaoEmitente()));
        menuCadastros.add(item("Configuração da NFS-e (nota de serviço - Valinhos / Campinas / Vinhedo)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Configuração da NFS-e",
                        admin -> nfse.NfseTelas.configurar(TelaMenuPrincipal.this))));
        menuCadastros.add(item("Configuração de E-mail (envio de documentos)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Configuração de E-mail",
                        admin -> email.TelaConfiguracaoEmail.abrir(TelaMenuPrincipal.this, admin))));
        menuCadastros.add(item("Sequência de Notas Fiscais (NF-e / NFC-e)  [2 Admins]", null,
                e -> abrirNumeracaoNotas()));
        menuCadastros.add(item("Impressora Térmica (configurar / testar)", null,
                e -> abrirConfiguracaoTermica()));

        // ---- Estoque ----
        JMenu menuEstoque = menu("Estoque (MM)", KeyEvent.VK_E);
        menuEstoque.add(item("EST - Estoque de Materiais (Ficha Kardex, ajustes e inventário)",
                KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK), e -> abrirEstoqueMateriais()));
        menuEstoque.add(item("ETQ - Impressão de Etiquetas (produtos, notas de entrada, texto livre e impressora)",
                KeyStroke.getKeyStroke(KeyEvent.VK_T, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), e -> abrirEtiquetas()));
        // 1.10.0: ficha (kit) dos equipamentos e controle de anexos (leitura dos codigos na venda)
        menuEstoque.add(item("Ficha / Kit dos Equipamentos (chopeira: engate, mangueiras, cilindro de CO2, transformador)", null,
                e -> abrirEmAba("Ficha / Kit", () -> new estoque.TelaKitEquipamento(usuarioLogado()))));
        menuEstoque.add(item("Controle de Anexos (ler código de barras da chopeira, barril, cilindro na venda) - opcional", null,
                e -> abrirEmAba("Controle de Anexos", () -> new estoque.TelaControleAnexos(usuarioLogado()))));
        menuEstoque.add(item("Produtos a Comprar (marcados com F10 na tela de Vendas) - Tela, A4, E-mail e Térmica", null,
                e -> abrirProdutosComprar()));
        menuEstoque.addSeparator();
        menuEstoque.add(item("Entrada de Notas NF-e (XML / PDF)  [Admin]", KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0),
                e -> { if (atalhoLiberado()) acionarEntradaNotas(); }));
        menuEstoque.add(item("Notas da SEFAZ - NF-e emitidas para a loja (certificado digital)  [Admin]",
                KeyStroke.getKeyStroke(KeyEvent.VK_D, InputEvent.CTRL_DOWN_MASK),
                e -> { if (atalhoLiberado()) acionarNotasSefaz(); }));
        menuEstoque.addSeparator();
        menuEstoque.add(item("Produtos Controlados (Equipamentos / Comodato)",
                KeyStroke.getKeyStroke(KeyEvent.VK_L, InputEvent.CTRL_DOWN_MASK),
                e -> abrirProdutosControlados()));
        menuEstoque.add(item("Marcar Produtos Controlados em lote (ex.: CHOPEIRAS)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Marcar produtos controlados em lote",
                        admin -> estoque.MarcarControladosLote.abrir(this, admin))));
        menuEstoque.add(item("Consulta de Produtos Controlados", null,
                e -> abrirConsultaProdutosControlados()));
        menuEstoque.addSeparator();
        menuEstoque.add(item("Integração entre Filiais (produtos, estoque e transferências)",
                KeyStroke.getKeyStroke(KeyEvent.VK_I, InputEvent.CTRL_DOWN_MASK),
                e -> abrirIntegracaoFiliais()));

        // ---- Financeiro ----
        JMenu menuFinanceiro = menu("Financeiro (FI)", KeyEvent.VK_F);
        // 1.34.0: modulos financeiros do VendasNFe (contas a pagar e a receber, caixa e relatorios) no banco do NewSystem
        menuFinanceiro.add(item("FI01 - Contas a pagar (lançar, parcelar, pagar, estornar)", null, e -> executar("FI01")));
        menuFinanceiro.add(item("FI02 - Contas a receber (lançar, parcelar, receber, estornar)", null, e -> executar("FI02")));
        menuFinanceiro.add(item("FI04 - Despesas: ler cupom, nota (PDF) ou XML e lançar a compra de uso e consumo", null, e -> executar("FI04")));
        menuFinanceiro.add(item("FI05 - Bancos e caixa: saldo, lançamentos, transferências e extrato", null, e -> executar("FI05")));
        menuFinanceiro.add(item("FI06 - Aviso de boletos e contas vencendo", null, e -> executar("FI06")));
        menuFinanceiro.add(item("BC01 - Bens de consumo (material de uso e consumo, saldo e histórico)", null, e -> executar("BC01")));
        menuFinanceiro.addSeparator();
        menuFinanceiro.add(item("Manutenção de Crediário (Ficha do Cliente / Baixas)", null,
                e -> abrirTelaManutencaoCrediario()));
        menuFinanceiro.add(item("Contas PIX / QR Code (Bradesco) - Cobranças e Baixas  [Admin]", null,
                e -> acionarManutencaoPix()));
        menuFinanceiro.addSeparator();
        JMenu subRelFin = new JMenu("Relatórios financeiros");
        subRelFin.add(item("FI03 - Fluxo de caixa (previsto x realizado, gráfico, PDF)", null, e -> executar("FI03")));
        subRelFin.add(item("RL06 - DRE gerencial (vendas, custos e despesas por plano de contas / centro de custo)  [Admin]", null,
                e -> executar("RL06")));
        subRelFin.add(item("Fechamento de Caixa do dia - PDF", null,
                e -> abrirEmAba("Fechamento de Caixa", () -> new relatoriovendas.TelaFechamentoCaixa(usuarioLogado()))));
        menuFinanceiro.add(subRelFin);
        menuFinanceiro.add(item("CT01 - Plano de contas e centros de custo  [Admin]", null, e -> executar("CT01")));

        // ---- Relatórios ----
        JMenu menuRelatorios = menu("Relatórios (IS)", KeyEvent.VK_R);
        menuRelatorios.add(item("Painel Geral de Relatórios  [Admin]", null,
                e -> executarRelatorioComAutenticacao("MENU", "Painel Geral de Relatórios")));
        menuRelatorios.add(item("Fechamento de Caixa do dia (total, crediário, à vista por forma, por caixa, conferência de dinheiro) - PDF", null,
                e -> abrirEmAba("Fechamento de Caixa", () -> new relatoriovendas.TelaFechamentoCaixa(usuarioLogado()))));
        menuRelatorios.add(item("Relatório Fiscal NF-e / NFC-e (emitidas, canceladas, inutilizadas) - PDF", null,
                e -> abrirRelatorioFiscal()));
        menuRelatorios.add(item("Produtos Agrupados - Vendas (pedidos / faturados) - Tela, PDF e E-mail", null,
                e -> abrirEmAba("Produtos Agrupados", () -> new relatoriovendas.TelaProdutosAgrupados(usuarioLogado()))));
        menuRelatorios.add(item("Ficha de Movimentação por Cliente (sintético / analítico, com resumo em litros) - Tela, PDF e E-mail", null,
                e -> abrirEmAba("Ficha por Cliente", () -> new relatoriovendas.TelaFichaClientes(usuarioLogado()))));
        menuRelatorios.add(item("Vendas por Tipo e Embalagem (chopp claro, escuro... 50 L, 40 L - total em litros) - Tela, PDF e E-mail", null,
                e -> abrirEmAba("Vendas por Tipo", () -> new relatoriovendas.TelaVendasPorTipo(usuarioLogado()))));
        menuRelatorios.add(item("Produtos a Comprar (marcados com F10 na tela de Vendas) - Tela, A4, E-mail e Térmica", null,
                e -> abrirProdutosComprar()));
        menuRelatorios.add(item("Movimento de Estoque por Notas Fiscais (entradas, NF-e, NFC-e) - Tela, PDF e E-mail", null,
                e -> abrirEmAba("Movimento por Notas", () -> new relatoriovendas.TelaMovimentoFiscal(usuarioLogado()))));
        menuRelatorios.add(item("Fechamento Fiscal por Tipo de Produto (litros: Pilsen, Escuro, Vinho, IPA...) - Tela, PDF e E-mail", null,
                e -> abrirEmAba("Fechamento por Tipo", () -> new relatoriovendas.TelaMapaTipos(usuarioLogado()))));
        menuRelatorios.addSeparator();

        JMenu subVendas = new JMenu("Vendas & Faturamento (SD)");
        subVendas.add(item("VA05 - Lista de Ordens de Venda", null,
                e -> executarRelatorioComAutenticacao("VA05", "Lista de Ordens de Venda")));
        subVendas.add(item("VF05 - Lista de Documentos de Faturamento", null,
                e -> executarRelatorioComAutenticacao("VF05", "Lista de Faturas / Notas")));
        subVendas.addSeparator();
        subVendas.add(item("ZSD01 - Resumo de Vendas Diárias", null,
                e -> executarRelatorioComAutenticacao("ZSD01", "Resumo de Vendas Diárias")));

        JMenu subEstoque = new JMenu("Materiais & Estoque (MM)");
        subEstoque.add(item("MB52 - Saldos de Estoque por Material", null,
                e -> executarRelatorioComAutenticacao("MB52", "Saldos de Estoque por Material")));
        subEstoque.add(item("MB5B - Estoque na Data Chave", null,
                e -> executarRelatorioComAutenticacao("MB5B", "Estoque em Data Histórica")));

        JMenu subFinanceiro = new JMenu("Financeiro & Contas a Receber (FI)");
        subFinanceiro.add(item("FBL5N - Posição de Crédito e Ficha do Cliente", null,
                e -> executarRelatorioComAutenticacao("FBL5N", "Partidas Em Aberto de Clientes")));
        subFinanceiro.add(item("S_ALR_87012168 - Análise de Antiguidade do Crediário", null,
                e -> executarRelatorioComAutenticacao("S_ALR_87012168", "Aging List / Crediário")));
        subFinanceiro.addSeparator();
        subFinanceiro.add(item("ZFI01 - Manutenção de Crediário (Ficha / Baixas)", null,
                e -> abrirTelaManutencaoCrediario()));

        menuRelatorios.add(subVendas);
        menuRelatorios.add(subEstoque);
        menuRelatorios.add(subFinanceiro);

        // ---- 1.9.4: Controle de Equipamentos (chopeiras / comodato) em um menu só ----
        JMenu menuEquipamentos = menu("Controle de Equipamentos", KeyEvent.VK_Q);
        // 1.10.0: a tela que abre ao clicar na chopeira, em primeiro e com o mesmo nome da janela
        JMenuItem itComodato = item("Controle de Equipamentos em Comodato (enviar, devolver, datas / agenda, placa de ativo)   Ctrl+L",
                null, e -> abrirProdutosControlados()); // o Ctrl+L já está no menu Estoque
        itComodato.setFont(itComodato.getFont().deriveFont(Font.BOLD));
        menuEquipamentos.add(itComodato);
        menuEquipamentos.add(item("Monitor em Tempo Real (equipamentos, pré-vendas e devedores)", null,
                e -> abrirMonitorTempoReal()));
        menuEquipamentos.addSeparator();
        menuEquipamentos.add(item("Consulta de Equipamentos (disponíveis / com cliente)", null,
                e -> abrirConsultaProdutosControlados()));
        menuEquipamentos.add(item("Marcar Produtos Controlados em lote (ex.: CHOPEIRAS)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Marcar produtos controlados em lote",
                        admin -> estoque.MarcarControladosLote.abrir(this, admin))));
        menuEquipamentos.addSeparator();
        menuEquipamentos.add(item("Pedido à Fábrica (barris: troca, empréstimo, devolução, receber cheios)", null,
                e -> abrirEmAba("Pedido à Fábrica", () -> new TelaPedidoFabrica(usuarioLogado()))));
        menuEquipamentos.add(item("Mapa dos clientes com equipamentos", null,
                e -> MapaEquipamentos.abrir(this, usuarioLogado())));
        menuEquipamentos.add(item("Ficha / Kit dos Equipamentos (o que vai junto com a chopeira)", null,
                e -> abrirEmAba("Ficha / Kit", () -> new estoque.TelaKitEquipamento(usuarioLogado()))));
        menuEquipamentos.add(item("Controle de Anexos (leitura dos códigos de barras na venda) - opcional", null,
                e -> abrirEmAba("Controle de Anexos", () -> new estoque.TelaControleAnexos(usuarioLogado()))));
        menuEquipamentos.add(item("Etiquetas dos Equipamentos (código de barras: chopeira, cilindro, barril)", null,
                e -> abrirEmAba("Etiquetas Equipamentos", () -> new etiqueta.EtiquetaEquipamento.Painel(usuarioLogado()))));
        menuEquipamentos.add(item("Calendário de Equipamentos (entrega / evento / retirada)", null,
                e -> abrirEmAba("Calendário Equipamentos", () -> new TelaCalendarioEquipamentos(usuarioLogado()))));
        menuEquipamentos.add(item("Relatório de Retirada com Rota (tela / A4 / PDF / e-mail / térmica / mapa)", null,
                e -> abrirEmAba("Rota de Retirada", () -> new relatoriovendas.TelaRotaRetirada(usuarioLogado()))));
        menuEquipamentos.addSeparator();
        menuEquipamentos.add(item("Relatório de Equipamentos (tela / PDF / e-mail)", null,
                e -> abrirEmAba("Relatório Equipamentos", () -> new relatoriovendas.TelaRelatorioEquipamentos(usuarioLogado()))));

        // ---- Agentes (todas as rotinas automaticas em um lugar) ----
        JMenu menuAgentes = menu("Agentes", KeyEvent.VK_G);
        menuAgentes.add(item("Central dos Agentes  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Central dos Agentes", admin -> abrirCentralAgentes())));
        menuAgentes.addSeparator();
        menuAgentes.add(item("Agente do App de Vendas (celular)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Agente do App de Vendas", admin -> abrirAgenteApp())));
        menuAgentes.add(item("Agente de Sequencia das Notas (pendentes / buracos / XMLs)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Agente de Sequencia das Notas", admin -> abrirAgenteSequencia())));
        menuAgentes.add(item("Agente de Integracao (vendas e produtos -> servidor externo)  [Admin]", null,
                e -> executarComAutorizacaoAdmin("Agente de Integracao", admin -> abrirAgenteIntegracao())));

        // ---- Utilitários ----
        JMenu menuUtilitarios = menu("Utilitários", KeyEvent.VK_U);
        menuUtilitarios.add(item("Backup do Banco de Dados", null, e -> abrirTelaBackup()));
        menuUtilitarios.add(item("Restaurar Backup do Banco de Dados (só administrador, 2 senhas)", null,   // 1.9.12
                e -> {
                    // so abre para quem esta logado como ADMINISTRADOR; ao restaurar pede a senha de 2 administradores
                    if (!AutorizacaoAdmin.usuarioLogadoEhAdmin()) {
                        JOptionPane.showMessageDialog(TelaMenuPrincipal.this, "Restaurar backup é só para ADMINISTRADOR.\n"
                                + "Entre no sistema com um usuário administrador.", "Restaurar Backup", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    TelaRestaurarBackup.abrir(TelaMenuPrincipal.this, AutorizacaoAdmin.usuarioLogado());
                }));
        menuUtilitarios.add(item("Gerar ZIP dos XMLs (contador)", null,
                e -> fiscal.DialogoZipXml.abrir(TelaMenuPrincipal.this)));
        menuUtilitarios.add(item("Pasta Fiscal (XML no servidor: CNPJ / ano / mês / NF-E / NFCE)", null,   // 1.9.9
                e -> fiscal.DialogoPastaFiscal.abrir(TelaMenuPrincipal.this)));
        menuUtilitarios.addSeparator();
        menuUtilitarios.add(item("Importar Produtos (Excel)", null, e -> executarImportadorProdutos()));
        menuUtilitarios.add(item("Importar Clientes (MSSQL Cadastro)  [Admin]", null, e -> executarImportadorClientes()));
        menuUtilitarios.addSeparator();
        menuUtilitarios.add(item("Consulta de Produtos MSSQL (TabPrecoLoja)  [Admin]", null,
                e -> acionarConsultaProdutosMSSQL()));
        menuUtilitarios.addSeparator();
        menuUtilitarios.add(item("Cadastro de Usuários  [Admin]", null, e -> acionarCadastroUsuarios()));

        // ---- Janelas (abas abertas) ----
        JMenu menuJanelas = menu("Janelas", KeyEvent.VK_J);
        menuJanelas.add(item("Ir para o Início", null, e -> abas.setSelectedIndex(0)));
        menuJanelas.addSeparator();
        menuJanelas.add(item("Fechar Aba Atual", KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK),
                e -> fecharAbaAtual()));
        menuJanelas.add(item("Fechar Todas as Abas", null, e -> fecharTodasAsAbas()));

        // ---- Ajuda ----
        JMenu menuAjuda = menu("Ajuda", KeyEvent.VK_A);
        // Dema: assistente de ajuda (mesmo do VendasNFe)
        menuAjuda.add(item("Dema: ajuda desta tela",
                KeyStroke.getKeyStroke(KeyEvent.VK_F1, InputEvent.CTRL_DOWN_MASK), e -> ajudaDaTelaAtual()));
        menuAjuda.add(item("Dema: conheça os módulos", null,
                e -> ajuda.Ajuda.mostrar(this, "MODULOS", "Os módulos do NewSystem")));
        menuAjuda.add(item("Dema: apresentação", null, e -> ajuda.Ajuda.apresentar(this, false)));
        menuAjuda.add(item("Manual do sistema (PDF)", null, e -> ajuda.ManualPdf.gerarEAbrir(this)));
        JCheckBoxMenuItem vozDema = new JCheckBoxMenuItem("Voz do Dema", ajuda.Voz.ligada());
        vozDema.addActionListener(e -> ajuda.Voz.setLigada(vozDema.isSelected()));
        menuAjuda.add(vozDema);
        menuAjuda.addSeparator();
        menuAjuda.add(item("Atalhos do Teclado", null, e -> mostrarAtalhos()));
        menuAjuda.add(item("Procurar atualização", null, e -> atualizacao.Atualizador.verificarAgora(this)));
        menuAjuda.add(item("Criar ícone na Área de Trabalho", null, e -> {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            String erro = atualizacao.AtalhoDesktop.criar();
            setCursor(Cursor.getDefaultCursor());
            if (erro == null) {
                JOptionPane.showMessageDialog(this, "Ícone \"NewSystem " + util.Versao.VERSAO + "\" criado na Área de Trabalho.",
                        "Ícone", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this, erro, "Ícone", JOptionPane.WARNING_MESSAGE);
            }
        }));
        menuAjuda.addSeparator();
        menuAjuda.add(item("Sobre o Sistema", null, e ->
                JOptionPane.showMessageDialog(this,
                        "Sistema de Vendas AGGM SD - Versão Java Swing\n\n"
                      + "Usuário: " + usuarioLogado() + "\n"
                      + "Banco: " + obterInfoXML(),
                        "Sobre", JOptionPane.INFORMATION_MESSAGE)));

        menuBar.add(menuVendas);
        menuBar.add(menuCadastros);
        menuBar.add(menuEstoque);
        menuBar.add(criarMenuManufatura());   // 1.34.0
        menuBar.add(menuEquipamentos);
        menuBar.add(menuFinanceiro);
        menuBar.add(menuRelatorios);
        menuBar.add(menuUtilitarios);
        menuBar.add(menuAgentes);
        menuBar.add(menuJanelas);
        menuBar.add(menuAjuda);
        // 1.9.9: o selo Aplica Digital fica no painel do topo (não na linha do menu)
        return menuBar;
    }

    private JMenu menu(String texto, int mnemonico) {
        JMenu m = new JMenu(texto);
        m.setMnemonic(mnemonico);
        return m;
    }

    private JMenuItem item(String texto, KeyStroke atalho, ActionListener acao) {
        JMenuItem i = new JMenuItem(texto);
        if (atalho != null) i.setAccelerator(atalho);
        i.addActionListener(acao);
        return i;
    }

    private void mostrarAtalhos() {
        String html = "<html><table cellpadding='3'>"
                + "<tr><td><b>F1</b></td><td>Tela de Vendas / PDV</td></tr>"
                + "<tr><td><b>F2</b></td><td>Cadastro de Clientes</td></tr>"
                + "<tr><td><b>F3</b></td><td>Cadastro de Produtos [Admin]</td></tr>"
                + "<tr><td><b>F4</b></td><td>Entrada de Notas NF-e (XML / PDF) [Admin]</td></tr><tr><td><b>Ctrl+D</b></td><td>Notas da SEFAZ - NF-e emitidas para a loja [Admin]</td></tr><tr><td><b>Ctrl+R</b></td><td>Reimprimir NFC-e (2ª via)</td></tr>"
                + "<tr><td><b>Ctrl+U</b></td><td>Cadastro de Usuários [Admin]</td></tr>"
                + "<tr><td><b>Ctrl+E</b></td><td>Cadastro de Empresas / Filiais [Admin]</td></tr>"
                + "<tr><td><b>Ctrl+O</b></td><td>Orçamentos</td></tr>"
                + "<tr><td><b>Ctrl+P</b></td><td>Pedido A4 / Ordem de Entrega (PDF)</td></tr>"
                + "<tr><td><b>Ctrl+I</b></td><td>Integração entre Filiais</td></tr>"
                + "<tr><td><b>Ctrl+F</b></td><td>Módulo Faturamento (NF-e dos pedidos do crediário)</td></tr>"
                + "<tr><td><b>Ctrl+L</b></td><td>Produtos Controlados (Equipamentos / Comodato)</td></tr>"
                + "<tr><td><b>Ctrl+W</b></td><td>Fechar a aba atual</td></tr>"
                + "<tr><td><b>Ctrl+PgUp / PgDn</b></td><td>Alternar entre as abas</td></tr>"
                + "<tr><td><b>Ctrl+Q</b></td><td>Sair do sistema</td></tr>"
                + "<tr><td><b>Alt+letra</b></td><td>Abre o menu (ex.: Alt+C = Cadastros)</td></tr>"
                + "</table><br><i>F1 a F4 funcionam na aba Início. Dentro de um programa aberto,<br>"
                + "essas teclas ficam livres para o próprio programa.</i></html>";
        JOptionPane.showMessageDialog(this, html, "Atalhos do Teclado", JOptionPane.INFORMATION_MESSAGE);
    }

    // =========================================================================
    // CABEÇALHO
    // =========================================================================
    private JPanel criarPainelTopo() {
        JPanel topo = new JPanel(new BorderLayout());
        topo.setBackground(AZUL_ESCURO);
        topo.setBorder(new EmptyBorder(14, 28, 14, 28));

        // Empresa configurada (emitente do emitente.properties / cadastro da empresa): razão social e CNPJ
        String razao = "", cnpj = "", ie = "", cidade = "";
        try {
            fiscal.ConfigFiscal.carregar();
            razao = fiscal.ConfigFiscal.NOME_EMITENTE.trim();
            cnpj = fiscal.ConfigFiscal.CNPJ_EMITENTE.trim();
            ie = fiscal.ConfigFiscal.IE_EMITENTE.trim();
            String mun = fiscal.ConfigFiscal.MUNICIPIO.trim(), uf = fiscal.ConfigFiscal.UF.trim();
            cidade = mun.isEmpty() ? "" : mun + (uf.isEmpty() ? "" : "/" + uf);
        } catch (Exception ex) {
            System.err.println("[Menu] Dados do emitente: " + ex.getMessage());
        }

        JPanel esquerda = new JPanel();
        esquerda.setOpaque(false);
        esquerda.setLayout(new BoxLayout(esquerda, BoxLayout.Y_AXIS));

        // 1ª linha: logo do tamanho de um ícone + razão social
        JLabel titulo = new JLabel(razao.isEmpty() ? "Painel de Controle" : razao);
        titulo.setFont(new Font(FONTE, Font.BOLD, 20));
        titulo.setForeground(Color.WHITE);
        ImageIcon logo = LogoSistema.icone(24); // mesmo arquivo do DANFE
        if (logo != null) {
            titulo.setIcon(logo);
            titulo.setIconTextGap(10);
        }
        titulo.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 2ª linha: CNPJ, IE, cidade e o sistema
        StringBuilder dados = new StringBuilder();
        if (!cnpj.isEmpty()) dados.append("CNPJ ").append(formatarCnpj(cnpj));
        if (!ie.isEmpty()) dados.append(dados.length() > 0 ? "   •   " : "").append("IE ").append(ie);
        if (!cidade.isEmpty()) dados.append(dados.length() > 0 ? "   •   " : "").append(cidade);
        dados.append(dados.length() > 0 ? "      |      " : "").append("ERP AGGM Sales & Distribution  v").append(util.Versao.VERSAO);
        JLabel subtitulo = new JLabel(dados.toString());
        subtitulo.setFont(new Font(FONTE, Font.PLAIN, 13));
        subtitulo.setForeground(new Color(170, 190, 212));
        subtitulo.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (cnpj.isEmpty()) subtitulo.setToolTipText("CNPJ não configurado (emitente.properties / Cadastro da Empresa)");

        esquerda.add(titulo);
        esquerda.add(Box.createVerticalStrut(2));
        esquerda.add(subtitulo);
        topo.setBorder(new EmptyBorder(8, 20, 8, 28));

        JPanel direita = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        direita.setOpaque(false);
        // 1.9.9: selo Aplica Digital no topo da tela (fundo azul-escuro: cores claras)
        JLabel selo = MarcaAplicaDigital.selo(22, 13f, new Color(200, 212, 226));
        selo.setText("<html><span style='color:#C8D4E2'>Aplica</span><b style='color:#7FC1FF'>Digital</b></html>");
        selo.setBorder(new EmptyBorder(0, 0, 0, 18));
        direita.add(selo);

        JPanel blocoUsuario = new JPanel();
        blocoUsuario.setOpaque(false);
        blocoUsuario.setLayout(new BoxLayout(blocoUsuario, BoxLayout.Y_AXIS));
        JLabel lblNome = new JLabel(saudacao() + ", " + usuarioLogado());
        lblNome.setFont(new Font(FONTE, Font.BOLD, 14));
        lblNome.setForeground(Color.WHITE);
        lblNome.setAlignmentX(Component.RIGHT_ALIGNMENT);
        JLabel lblPerfil = criarTag(usuarioEhAdmin() ? "ADMINISTRADOR" : "OPERADOR",
                usuarioEhAdmin() ? LARANJA : new Color(90, 150, 210));
        lblPerfil.setAlignmentX(Component.RIGHT_ALIGNMENT);
        blocoUsuario.add(lblNome);
        blocoUsuario.add(Box.createVerticalStrut(4));
        blocoUsuario.add(lblPerfil);

        JButton btnSair = new JButton("Sair");
        btnSair.setFont(new Font(FONTE, Font.BOLD, 12));
        btnSair.setForeground(Color.WHITE);
        btnSair.setBackground(LARANJA);
        btnSair.setOpaque(true);
        btnSair.setContentAreaFilled(true);
        btnSair.setBorderPainted(false);
        btnSair.setFocusPainted(false);
        btnSair.setBorder(new EmptyBorder(8, 18, 8, 18));
        btnSair.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnSair.addActionListener(e -> confirmarSaida());

        // "?" do Dema: explica a tela (aba) aberta - também Ctrl+F1
        JButton btnAjuda = ajuda.Ajuda.botao("PADRAO", "Ajuda");
        for (java.awt.event.ActionListener al : btnAjuda.getActionListeners()) btnAjuda.removeActionListener(al);
        btnAjuda.addActionListener(e -> ajudaDaTelaAtual());
        btnAjuda.setToolTipText("Ajuda desta tela com o Dema (Ctrl+F1)");
        btnAjuda.setIcon(new ajuda.Ajuda.IconeAjuda(28));

        direita.add(btnAjuda);
        direita.add(blocoUsuario);
        direita.add(btnSair);

        topo.add(esquerda, BorderLayout.WEST);
        topo.add(direita, BorderLayout.EAST);
        return topo;
    }

    /** Dema explica a aba aberta (pelo título da aba: "Vendas / PDV", "Orçamentos"...). */
    private void ajudaDaTelaAtual() {
        int i = abas.getSelectedIndex();
        String titulo = i >= 0 ? abas.getTitleAt(i) : "Início";
        ajuda.Ajuda.mostrar(this, "@" + titulo, titulo);
    }

    /** 39535064000122 -> 39.535.064/0001-22 (CPF também, se tiver 11 números). */
    private static String formatarCnpj(String doc) {
        String n = doc.replaceAll("\\D", "");
        if (n.length() == 14) return n.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        if (n.length() == 11) return n.replaceFirst("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        return doc;
    }

    private String saudacao() {
        int hora = Integer.parseInt(new SimpleDateFormat("HH").format(new Date()));
        return hora < 12 ? "Bom dia" : hora < 18 ? "Boa tarde" : "Boa noite";
    }

    // =========================================================================
    // ÁREA CENTRAL: CARTÕES AGRUPADOS POR SEÇÃO
    // =========================================================================
    private JComponent criarPainelCentral() {
        JPanel conteudo = new JPanel();
        conteudo.setOpaque(false);
        conteudo.setLayout(new BoxLayout(conteudo, BoxLayout.Y_AXIS));
        conteudo.setBorder(new EmptyBorder(24, 28, 24, 28));

        conteudo.add(criarSecao("Vendas e Atendimento",
                new Cartao("PDV", "Tela de Vendas", "Abrir o caixa e lançar vendas", "F1", false, AZUL,
                        () -> abrirTelaVendas(false)),
                new Cartao("ORC", "Orçamentos", "Orçamento A4 / 80mm e conversão em venda", "Ctrl+O", false, AZUL,
                        this::abrirOrcamentos),
                new Cartao("MON", "Monitor Tempo Real", "Pré-vendas e crediário", null, false, AZUL,
                        this::abrirMonitorTempoReal),
                new Cartao("CRD", "Crediário", "Ficha do cliente e baixas", null, false, AZUL,
                        this::abrirTelaManutencaoCrediario),
                new Cartao("PIX", "Contas PIX", "Chave, QR Code Bradesco e baixas", null, true, AZUL,
                        this::acionarManutencaoPix),
                new Cartao("FAT", "Módulo Faturamento", "Pedidos do crediário em NF-e", "Ctrl+F", false, AZUL,
                        this::abrirModuloFaturamento),
                new Cartao("CAN", "Cancelar Pedido", "Estorno, volta ao estoque (2 senhas)", null, false, AZUL,
                        this::abrirCancelamentoPedido),
                new Cartao("DEV", "Devolução / Troca", "Volta ao estoque e crédito do cliente", null, false, AZUL,
                        this::abrirDevolucao),
                new Cartao("REL", "Relatórios", "Vendas, estoque e financeiro", null, true, AZUL,
                        () -> executarRelatorioComAutenticacao("MENU", "Painel Geral de Relatórios"))));

        conteudo.add(Box.createVerticalStrut(26));

        conteudo.add(criarSecao("Cadastros",
                new Cartao("CLI", "Clientes", "Incluir ou alterar clientes", "F2", false, VERDE,
                        () -> abrirTelaVendas(true)),
                new Cartao("PRD", "Produtos", "Cadastro e manutenção", "F3", true, VERDE,
                        this::acionarCadastroProduto),
                new Cartao("USR", "Usuários", "Acessos, perfis e senhas", "Ctrl+U", true, VERDE,
                        this::acionarCadastroUsuarios),
                new Cartao("EMP", "Empresas", "Dados da empresa e filiais", "Ctrl+E", true, VERDE,
                        this::acionarCadastroEmpresas),
                new Cartao("SEQ", "Sequência de Notas", "Numeração NF-e / NFC-e (2 senhas)", null, false, VERDE,
                        this::abrirNumeracaoNotas)));

        conteudo.add(Box.createVerticalStrut(26));

        conteudo.add(criarSecao("Sistema",
                new Cartao("EST", "Estoque de Materiais", "Ficha Kardex, ajustes e inventário", null, false, ROXO,
                        this::abrirEstoqueMateriais),
                new Cartao("ETQ", "Etiquetas", "Produtos, notas de entrada e texto livre", "Ctrl+Shift+T", false, ROXO,
                        this::abrirEtiquetas),
                new Cartao("CMP", "Produtos a Comprar", "Marcados com F10 nas Vendas", null, false, ROXO,
                        this::abrirProdutosComprar),
                new Cartao("NFe", "Entrada de NF-e", "Importar nota por XML ou PDF", "F4", true, ROXO,
                        this::acionarEntradaNotas),
                new Cartao("DFe", "Notas da SEFAZ", "NF-e emitidas para a loja (certificado)", "Ctrl+D", true, ROXO,
                        this::acionarNotasSefaz),
                new Cartao("BKP", "Backup", "Cópia do banco MySQL", null, false, ROXO,
                        this::abrirTelaBackup),
                new Cartao("IMP", "Importar Dados", "Produtos (Excel) e clientes (MSSQL)", null, false, ROXO,
                        this::escolherImportacao),
                new Cartao("CTL", "Controle de Equipamentos", "Chopeiras em comodato: enviar, devolver, agenda", "Ctrl+L", false, ROXO,
                        this::abrirProdutosControlados),
                new Cartao("INT", "Integração Filiais", "Produtos, estoque e transferências", "Ctrl+I", false, ROXO,
                        this::abrirIntegracaoFiliais),
                new Cartao("MAN", "Manufatura", "Fábrica: lotes, quarentena e ficha de custo", null, true, ROXO,
                        this::acionarManufatura)));


        PainelRolavel fundo = new PainelRolavel();
        fundo.setBackground(FUNDO);
        fundo.add(conteudo, BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(fundo,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().setBackground(FUNDO);

        // Quantidade de colunas conforme a largura da janela
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                ajustarColunas(scroll.getViewport().getWidth());
            }
        });
        return scroll;
    }

    private void ajustarColunas(int largura) {
        int colunas = largura >= 1180 ? 4 : 2;
        for (JPanel grade : gradesCartoes) {
            GridLayout gl = (GridLayout) grade.getLayout();
            if (gl.getColumns() != colunas) {
                gl.setColumns(colunas);
                grade.revalidate();
            }
        }
    }

    /** Painel que acompanha a largura da janela (evita barra de rolagem horizontal). */
    private static class PainelRolavel extends JPanel implements Scrollable {
        PainelRolavel() { super(new BorderLayout()); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 32; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }

    private JPanel criarSecao(String titulo, Cartao... cartoes) {
        JPanel secao = new JPanel(new BorderLayout(0, 10));
        secao.setOpaque(false);

        JLabel lbl = new JLabel(titulo.toUpperCase());
        lbl.setFont(new Font(FONTE, Font.BOLD, 12));
        lbl.setForeground(TEXTO_SUAVE);
        lbl.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDA),
                new EmptyBorder(0, 2, 6, 0)));

        JPanel grade = new JPanel(new GridLayout(0, 4, 16, 16));
        grade.setOpaque(false);
        gradesCartoes.add(grade);
        for (Cartao c : cartoes) grade.add(c);

        secao.add(lbl, BorderLayout.NORTH);
        secao.add(grade, BorderLayout.CENTER);
        return secao;
    }

    /** Cartão clicável com selo, título, descrição e etiquetas (atalho / ADMIN). */
    private class Cartao extends JPanel {
        private final Color cor;
        private boolean destaque;

        Cartao(String sigla, String titulo, String descricao, String atalho, boolean admin,
               Color cor, Runnable acao) {
            this.cor = cor;
            setOpaque(false);
            setLayout(new BorderLayout(12, 0));
            setBorder(new EmptyBorder(14, 18, 14, 12));
            setPreferredSize(new Dimension(230, 88));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFocusable(true);
            setToolTipText(titulo + " - " + descricao + (admin ? " (requer administrador)" : ""));

            add(new Selo(sigla, cor), BorderLayout.WEST);

            // Linha do título: nome à esquerda, etiquetas (atalho / ADMIN) à direita
            JLabel lblTitulo = new JLabel(titulo);
            lblTitulo.setFont(new Font(FONTE, Font.BOLD, 15));
            lblTitulo.setForeground(TEXTO);

            JPanel etiquetas = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            etiquetas.setOpaque(false);
            if (atalho != null) etiquetas.add(criarTag(atalho, CINZA));
            if (admin) etiquetas.add(criarTag("ADMIN", LARANJA));

            JPanel linhaTitulo = new JPanel(new BorderLayout(6, 0));
            linhaTitulo.setOpaque(false);
            linhaTitulo.add(lblTitulo, BorderLayout.CENTER);
            linhaTitulo.add(etiquetas, BorderLayout.EAST);
            linhaTitulo.setAlignmentX(Component.LEFT_ALIGNMENT);
            linhaTitulo.setMaximumSize(new Dimension(Integer.MAX_VALUE, linhaTitulo.getPreferredSize().height));

            JLabel lblDescricao = new JLabel(descricao);
            lblDescricao.setFont(new Font(FONTE, Font.PLAIN, 12));
            lblDescricao.setForeground(TEXTO_SUAVE);
            lblDescricao.setAlignmentX(Component.LEFT_ALIGNMENT);

            JPanel textos = new JPanel();
            textos.setOpaque(false);
            textos.setLayout(new BoxLayout(textos, BoxLayout.Y_AXIS));
            textos.add(Box.createVerticalGlue());
            textos.add(linhaTitulo);
            textos.add(Box.createVerticalStrut(4));
            textos.add(lblDescricao);
            textos.add(Box.createVerticalGlue());
            add(textos, BorderLayout.CENTER);

            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { destaque = true; repaint(); }
                @Override public void mouseExited(MouseEvent e)  { destaque = false; repaint(); }
                @Override public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) acao.run();
                }
            };
            addMouseListener(mouse);

            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e)   { repaint(); }
            });
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "executar");
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "executar");
            getActionMap().put("executar", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { acao.run(); }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), arco = 12;
            boolean ativo = destaque || isFocusOwner();

            // sombra suave
            g2.setColor(new Color(0, 0, 0, ativo ? 22 : 10));
            g2.fillRoundRect(1, 3, w - 2, h - 3, arco, arco);

            // fundo
            g2.setColor(ativo ? new Color(248, 251, 255) : Color.WHITE);
            g2.fillRoundRect(0, 0, w - 1, h - 3, arco, arco);

            // barra lateral colorida
            g2.setClip(new java.awt.geom.RoundRectangle2D.Float(0, 0, w - 1, h - 3, arco, arco));
            g2.setColor(cor);
            g2.fillRect(0, 0, 5, h);
            g2.setClip(null);

            // borda
            g2.setColor(ativo ? cor : BORDA);
            g2.drawRoundRect(0, 0, w - 1, h - 3, arco, arco);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Círculo colorido com a sigla da opção. */
    private static class Selo extends JComponent {
        private final String sigla;
        private final Color cor;

        Selo(String sigla, Color cor) {
            this.sigla = sigla;
            this.cor = cor;
            setPreferredSize(new Dimension(46, 46));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int d = 46;
            int y = (getHeight() - d) / 2;
            g2.setColor(new Color(cor.getRed(), cor.getGreen(), cor.getBlue(), 30));
            g2.fillOval(0, y, d, d);
            g2.setColor(cor);
            g2.setFont(new Font(FONTE, Font.BOLD, sigla.length() > 3 ? 10 : 12));
            FontMetrics fm = g2.getFontMetrics();
            int tx = (d - fm.stringWidth(sigla)) / 2;
            int ty = y + (d - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(sigla, tx, ty);
            g2.dispose();
        }
    }

    private static JLabel criarTag(String texto, Color cor) {
        JLabel tag = new JLabel(texto) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        tag.setFont(new Font(FONTE, Font.BOLD, 10));
        tag.setForeground(Color.WHITE);
        tag.setBackground(cor);
        tag.setOpaque(false);
        tag.setBorder(new EmptyBorder(2, 7, 2, 7));
        return tag;
    }

    // =========================================================================
    // BARRA DE STATUS
    // =========================================================================
    private JPanel criarBarraStatus() {
        JPanel barra = new JPanel(new BorderLayout());
        barra.setBackground(new Color(228, 233, 239));
        barra.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, BORDA),
                new EmptyBorder(5, 16, 5, 16)));

        JPanel info = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        info.setOpaque(false);
        int perfil = SessaoUsuario.getInstancia().getPerfilAcesso();
        info.add(itemStatus("Usuário", usuarioLogado()));
        info.add(separadorStatus());
        info.add(itemStatus("Perfil", perfil == 1 ? "Administrador" : "Operador (" + perfil + ")"));
        info.add(separadorStatus());
        info.add(itemStatus("IP", obterIpLocal()));
        info.add(separadorStatus());
        info.add(itemStatus("Banco", obterInfoXML()));
        info.add(separadorStatus());
        // Arquivo do emitente (chave de emissão NF-e / NFC-e) que ESTE computador está usando
        String emitente;
        try { emitente = fiscal.ArquivoEmitente.descricaoEmUso(); } catch (Throwable t) { emitente = "?"; }
        info.add(itemStatus("Emitente", emitente));

        lblRelogio.setFont(new Font(FONTE, Font.PLAIN, 12));
        lblRelogio.setForeground(TEXTO);

        // 1.9.9: no CENTRO (antes WEST): em tela menor os textos são cortados em vez de passar por cima do relógio
        barra.add(info, BorderLayout.CENTER);
        // à direita: relógio (1.9.8: o selo Aplica Digital foi para o topo, ao lado do menu)
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        dir.setOpaque(false);
        dir.add(lblRelogio);
        barra.add(dir, BorderLayout.EAST);
        return barra;
    }

    private JLabel itemStatus(String rotulo, String valor) {
        JLabel l = new JLabel("<html><span style='color:#647080'>" + rotulo + ":</span> <b>" + valor + "</b></html>");
        l.setFont(new Font(FONTE, Font.PLAIN, 12));
        l.setForeground(TEXTO);
        return l;
    }

    private JComponent separadorStatus() {
        JLabel s = new JLabel("|");
        s.setForeground(BORDA.darker());
        s.setBorder(new EmptyBorder(0, 12, 0, 12));
        return s;
    }

    private void iniciarRelogio() {
        SimpleDateFormat fmt = new SimpleDateFormat("EEEE, dd/MM/yyyy  HH:mm:ss", new java.util.Locale("pt", "BR"));
        Runnable atualizar = () -> lblRelogio.setText(fmt.format(new Date()));
        atualizar.run();
        javax.swing.Timer timer = new javax.swing.Timer(1000, e -> atualizar.run());
        timer.start();
    }

    private String obterIpLocal() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private String obterInfoXML() {
        // servidor:porta/banco e o caminho do configuracao.xml em uso (util.Conexao)
        return util.Conexao.descricao();
    }

    // =========================================================================
    // ABERTURA DAS TELAS
    // =========================================================================
    private void confirmarSaida() {
        int abertas = abas.getTabCount() - 1;
        String msg = abertas > 0
                ? "Existem " + abertas + " tela(s) aberta(s). Dados não salvos serão perdidos.\n\nDeseja realmente sair do sistema?"
                : "Deseja realmente sair do sistema?";
        int r = JOptionPane.showConfirmDialog(this, msg,
                "Sair", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r == JOptionPane.YES_OPTION) {
            // 1.9.2: antes de fechar, envia a integracao (se a loja for integrada) e faz o backup do banco
            try { RotinaSaida.executar(this); } catch (Throwable ignored) { }
            System.exit(0);
        }
    }

    /** Produtos a Comprar: lista dos produtos marcados com F10 na tela de Vendas (tela, A4, e-mail e termica). */
    private void abrirProdutosComprar() {
        abrirEmAba("Produtos a Comprar", () -> new compras.TelaProdutosComprar(usuarioLogado()));
    }

    /** ETQ - Impressao de Etiquetas: modulo independente (produtos, notas de entrada, texto livre, historico, impressora). */
    private void abrirEtiquetas() {
        abrirEmAba("ETQ - Etiquetas", () -> new etiqueta.ModuloEtiquetas(usuarioLogado()));
    }

    // =========================================================================
    // 1.34.0: FINANCEIRO (telas do VendasNFe) - a janela principal atende os pedidos das telas
    // =========================================================================
    /** Abre a tela do Financeiro pelo código (menu e atalhos das próprias telas: FI01, FI02, RL06...). */
    @Override
    public void executar(String codigo) {
        String cod = codigo == null ? "" : codigo.trim().toUpperCase();
        if ("FN01".equals(cod)) {
            abrirEmAba("Fornecedores", cadastro.TelaFornecedores::new);
            return;
        }
        if ("FI06".equals(cod)) {
            financeiro.ModuloFinanceiro.avisoVencimentos(this);
            return;
        }
        String titulo = financeiro.ModuloFinanceiro.titulo(cod);
        if (titulo == null) {
            JOptionPane.showMessageDialog(this, "A opção " + cod + " do VendasNFe ainda não está no NewSystem.", "Financeiro",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Runnable abrir = () -> abrirEmAba(titulo, () -> financeiro.ModuloFinanceiro.criar(cod));
        // DRE e plano de contas mostram o resultado da empresa: só administrador
        if ("RL06".equals(cod) || "CT01".equals(cod)) executarComAutorizacaoAdmin(titulo, admin -> abrir.run());
        else abrir.run();
    }

    /** Mensagem das telas do Financeiro (sucesso, aviso, erro). */
    @Override
    public void mensagem(String texto, int tipo) {
        int t = tipo == financeiro.ModuloFinanceiro.MSG_ERRO ? JOptionPane.ERROR_MESSAGE
                : tipo == financeiro.ModuloFinanceiro.MSG_AVISO ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE;
        JOptionPane.showMessageDialog(this, texto, "Financeiro", t);
    }

    /** DRE / avisos: abre o contas a pagar ou a receber já no título. */
    @Override
    public void abrirTitulo(String tipo, int tituloId, java.util.Date vencimento) {
        String cod = financeiro.ModuloFinanceiro.codigoTitulos(tipo);
        executar(cod);
        String titulo = financeiro.ModuloFinanceiro.titulo(cod);
        for (int i = 1; i < abas.getTabCount(); i++) {
            if (titulo.equals(abas.getTitleAt(i))) {
                Component c = abas.getComponentAt(i);
                Component tela = c instanceof Container && ((Container) c).getComponentCount() == 1
                        ? ((Container) c).getComponent(0) : c;
                financeiro.ModuloFinanceiro.localizar(c, tituloId, vencimento);
                financeiro.ModuloFinanceiro.localizar(tela, tituloId, vencimento);
            }
        }
    }

    /** DRE: a venda que formou a receita. */
    @Override
    public void abrirPreVenda(int vendaId) {
        JOptionPane.showMessageDialog(this, "Pedido " + vendaId + ": consulte em Vendas (VA05 - Lista de Ordens de Venda).",
                "Financeiro", JOptionPane.INFORMATION_MESSAGE);
    }

    // 1.34.0: MANUFATURA (fabrica de cerveja) - modulo separado em tela inteira, so administradores
    private JMenu criarMenuManufatura() {
        JMenu m = menu("Manufatura (PP)", KeyEvent.VK_M);
        m.add(item("MAN - Manufatura: insumos, fórmulas, lotes, quarentena e ficha de custo  [Admin]", null,
                e -> acionarManufatura()));
        return m;
    }

    /** Abre o modulo Manufatura (tela inteira). So administrador: logado como admin ou com a senha de um. */
    private void acionarManufatura() {
        executarComAutorizacaoAdmin("Manufatura (fábrica de cerveja)",
                admin -> manufatura.ModuloManufatura.abrir(usuarioLogado(), admin));
    }

    /** EST - Estoque de Materiais: ficha Kardex (consulta livre); ajustes pedem administrador na hora de gravar. */
    private void abrirEstoqueMateriais() {
        abrirEmAba("EST - Estoque", () -> new estoque.ModuloEstoqueMateriais(usuarioLogado()));
    }

    private void consultaEstoqueEmDesenvolvimento() {
        JOptionPane.showMessageDialog(this, "Módulo de Consulta de Estoque em desenvolvimento.",
                "Informação", JOptionPane.INFORMATION_MESSAGE);
    }

    private void escolherImportacao() {
        Object[] opcoes = {"Produtos (Excel)", "Clientes (MSSQL)", "Cancelar"};
        int r = JOptionPane.showOptionDialog(this, "O que deseja importar?", "Importar Dados",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opcoes, opcoes[0]);
        if (r == 0) executarImportadorProdutos();
        else if (r == 1) executarImportadorClientes();
    }

    private void abrirRelatorio(String tcode, String titulo) {
        if (!"MENU".equals(tcode)) {
            JOptionPane.showMessageDialog(this,
                    "Executando Transação AGGM: [" + tcode + "]\n" + titulo,
                    "AGGM Information System", JOptionPane.INFORMATION_MESSAGE);
        }
        GerenciadorRelatorios.exibirTodosOsRelatorios(this);
    }

    private void abrirTelaCadastroUsuarios(String nomeAdministrador) {
        abrirEmAba("Usuários", () -> ManutencaoUsuario.criarComAdministrador(this, nomeAdministrador));
    }

    private void abrirMonitorTempoReal() {
        abrirEmAba("Monitor Tempo Real", () -> {
            MonitorVendasTempoReal monitor = new MonitorVendasTempoReal();
            // coloca as chopeiras/equipamentos (ícones) na área "PRODUTOS CONTROLADOS"
            PainelProdutosControlados.instalarNoMonitor(monitor, usuarioLogado());
            return monitor;
        });
    }

    private void abrirTelaManutencaoCrediario() {
        abrirEmAba("Crediário", () -> new TelaManutencaoCrediario(this));
    }

    /** Módulo Faturamento (pacote faturamento, independente do PDV): pedidos do crediário em NF-e. */
    private void abrirModuloFaturamento() {
        abrirEmAba("Faturamento", () -> new faturamento.ModuloFaturamento(usuarioLogado(),
                () -> abrirTelaVendas(true),      // "ir para o cadastro" do cliente
                this::acionarCadastroProduto));   // "ir para o cadastro" do produto (pede senha de admin)
    }

    /** Central dos Agentes: uma aba com todos os agentes (App de Vendas, Sequencia das Notas). */
    private void abrirCentralAgentes() {
        abrirEmAba("Central dos Agentes", () -> new agente.CentralAgentes(qual -> {
            if ("app".equals(qual)) abrirAgenteApp();
            else if ("sequencia".equals(qual)) abrirAgenteSequencia();
            else if ("zip".equals(qual)) fiscal.DialogoZipXml.abrir(TelaMenuPrincipal.this);
            else if ("integracao".equals(qual)) abrirAgenteIntegracao();
        }));
    }

    private void abrirAgenteApp() {
        abrirEmAba("Agente App de Vendas", agente.TelaAgenteVendas::new);
    }

    private void abrirAgenteIntegracao() {
        abrirEmAba("Agente de Integracao", integracao.TelaAgenteIntegracao::new);
    }

    private void abrirAgenteSequencia() {
        abrirEmAba("Agente de Sequencia", numeracao.TelaAgenteSequencia::new);
    }

    /** Sequência da NF-e / NFC-e (pacote numeracao, independente). Alterar exige a senha de 2 administradores. */
    private void abrirNumeracaoNotas() {
        abrirEmAba("Sequência de Notas", () -> new numeracao.ModuloNumeracaoNotas(usuarioLogado()));
    }

    /** Relatório Fiscal (pacote relatoriofiscal): NF-e 55 / NFC-e 65 do período em PDF, com totais. */
    private void abrirRelatorioFiscal() {
        abrirEmAba("Relatório Fiscal", () -> new relatoriofiscal.TelaRelatorioFiscal(usuarioLogado()));
    }

    /** Devolução / troca (pacote devolucao): ficha de devolução, estoque/perda e crédito de troca do cliente. */
    private void abrirDevolucao() {
        abrirEmAba("Devolução / Troca", () -> new devolucao.ModuloDevolucao(usuarioLogado()));
    }

    /** Cancelamento de pedido (pacote cancelamento, independente). As 2 senhas são pedidas no ato do cancelamento. */
    private void abrirCancelamentoPedido() {
        abrirEmAba("Cancelar Pedido", () -> new cancelamento.ModuloCancelamentoPedido(usuarioLogado(), this::abrirOrcamentoNumero));
    }

    /** Carta de Correcao Eletronica da NF-e (pacote cartacorrecao). A senha de administrador e pedida no envio. */
    private void abrirCartaCorrecao() {
        abrirEmAba("Carta de Correção", () -> new cartacorrecao.ModuloCartaCorrecao(usuarioLogado()));
    }

    /** Cancelamento de NF-e / NFC-e na SEFAZ (pacote cancelamento). Depois oferece cancelar o pedido da nota. */
    private void abrirCancelamentoNota() {
        abrirEmAba("Cancelar NF-e / NFC-e", () -> new cancelamento.ModuloCancelamentoNota(usuarioLogado(),
                this::abrirCancelamentoPedidoNoNumero));
    }

    /** Abre (ou seleciona) a aba Cancelar Pedido ja pesquisando o pedido informado. */
    private void abrirCancelamentoPedidoNoNumero(long numeroPedido) {
        abrirCancelamentoPedido();
        for (int i = 1; i < abas.getTabCount(); i++) {
            if ("Cancelar Pedido".equals(abas.getTitleAt(i))) {
                cancelamento.ModuloCancelamentoPedido m = procurarModuloPedido(abas.getComponentAt(i));
                if (m != null) m.localizar(numeroPedido);
                return;
            }
        }
    }

    private static cancelamento.ModuloCancelamentoPedido procurarModuloPedido(Component c) {
        if (c instanceof cancelamento.ModuloCancelamentoPedido) return (cancelamento.ModuloCancelamentoPedido) c;
        if (c instanceof Container) {
            for (Component f : ((Container) c).getComponents()) {
                cancelamento.ModuloCancelamentoPedido m = procurarModuloPedido(f);
                if (m != null) return m;
            }
        }
        return null;
    }

    /** Integração entre Filiais (pacote integracao, independente): produtos, estoque, transferências e faturamento. */
    private void abrirIntegracaoFiliais() {
        abrirEmAba("Integração Filiais", () -> new integracao.ModuloIntegracao(usuarioLogado()));
    }

    private void abrirTelaCadastroProduto() {
        abrirEmAba("Produtos", CadastroProdutoSAP::new);
    }

    /** Módulo de orçamentos. Ao converter um orçamento, reabre a Tela de Vendas para carregar a pré-venda. */
    private void abrirOrcamentos() {
        abrirEmAba("Orçamentos", () -> moduloOrcamento = new orcamento.ModuloOrcamento(usuarioLogado(), this::carregarOrcamentoNoPdv));
    }

    /** Tela de Orçamentos aberta por último (para abrir nela o orçamento clonado de um pedido). */
    private orcamento.ModuloOrcamento moduloOrcamento;

    /** Abre (ou seleciona) a aba Orçamentos já com o orçamento informado. */
    private void abrirOrcamentoNumero(long idOrcamento) {
        abrirOrcamentos();
        if (moduloOrcamento != null) moduloOrcamento.abrirOrcamento(idOrcamento);
    }

    /**
     * Orçamento convertido: leva os itens para a Tela de Vendas.
     * Se ela já estiver aberta, carrega a pré-venda nela; senão abre já carregada.
     */
    private void carregarOrcamentoNoPdv(orcamento.OrcamentoRepository.Conversao cv) {
        for (int i = 1; i < abas.getTabCount(); i++) {
            if ("Vendas / PDV".equals(abas.getTitleAt(i)) && telaVendasAberta != null && telaVendasAberta.isDisplayable()) {
                abas.setSelectedIndex(i);
                telaVendasAberta.carregarItensPreVendaBanco(cv.ip, String.valueOf(cv.codCliente), cv.dataHora);
                return;
            }
        }
        SistemaVendasSAPExtendido.CARREGAR_PRE_VENDA_SEM_PERGUNTAR = true;
        abrirTelaVendas(false);
        SistemaVendasSAPExtendido.CARREGAR_PRE_VENDA_SEM_PERGUNTAR = false;
    }

    /** Controle de equipamentos (chopeiras etc.): enviar, devolver, histórico. */
    private void abrirProdutosControlados() {
        abrirEmAba("Controle de Equipamentos", () -> new ModuloEquipamentos(usuarioLogado(), null));
    }

    /** Consulta dos produtos controlados: totais disponíveis / com cliente. */
    private void abrirConsultaProdutosControlados() {
        abrirEmAba("Consulta Controlados", () -> new ConsultaEquipamentos(usuarioLogado()));
    }

    private void abrirTelaVendas(boolean abrirNaFichaCliente) {
        abrirEmAba(abrirNaFichaCliente ? "Clientes" : "Vendas / PDV", () -> {
            SistemaVendasSAPExtendido telaVendas =
                    new SistemaVendasSAPExtendido(SessaoUsuario.getInstancia().getUsuario(), usuarioEhAdmin());
            if (!abrirNaFichaCliente) telaVendasAberta = telaVendas;
            if (abrirNaFichaCliente) {
                JTabbedPane tabs = localizarTabbedPane(telaVendas.getContentPane());
                if (tabs != null && tabs.getTabCount() > 1) {
                    tabs.setSelectedIndex(1);
                }
            }
            return telaVendas;
        });
    }

    private JTabbedPane localizarTabbedPane(Container container) {
        for (Component c : container.getComponents()) {
            if (c instanceof JTabbedPane) return (JTabbedPane) c;
            if (c instanceof Container) {
                JTabbedPane res = localizarTabbedPane((Container) c);
                if (res != null) return res;
            }
        }
        return null;
    }

    private void abrirTelaBackup() {
        abrirEmAba("Backup", () -> new TelaBackupMySQL(this));
    }

    // =========================================================================
    // ÁREA DE TRABALHO EM ABAS
    // -------------------------------------------------------------------------
    // Os programas continuam como foram feitos. Aqui a tela é criada mas NÃO é
    // exibida em janela própria: o conteúdo dela vai para uma aba desta tela.
    // Funciona com:
    //   - JFrame / JDialog      -> usa o conteúdo da janela (menus, botões, atalhos)
    //   - JInternalFrame        -> usa o conteúdo do frame interno
    //   - JPanel / JComponent   -> coloca o próprio painel na aba
    //   - outro tipo            -> abre do jeito antigo (setVisible)
    // =========================================================================
    private interface FabricaTela {
        Object criar() throws Exception;
    }

    private JComponent criarAreaTrabalho() {
        abas.setFont(new Font(FONTE, Font.PLAIN, 13));
        abas.setBackground(FUNDO);
        abas.addTab(ABA_INICIO, criarPainelCentral());

        // botão do meio do mouse fecha a aba
        abas.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    int i = abas.indexAtLocation(e.getX(), e.getY());
                    if (i > 0) fecharAba(abas.getComponentAt(i));
                }
            }
        });
        return abas;
    }

    private void abrirEmAba(String titulo, FabricaTela fabrica) {
        // Já aberta? Só seleciona.
        for (int i = 1; i < abas.getTabCount(); i++) {
            if (titulo.equals(abas.getTitleAt(i))) {
                abas.setSelectedIndex(i);
                return;
            }
        }

        Object tela;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            tela = fabrica.criar();
        } catch (Exception e) {
            mostrarErroAbertura(titulo, e);
            return;
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        if (tela == null) return; // ex.: acesso negado

        if (tela instanceof Window && tela instanceof RootPaneContainer) {
            embutirJanela(titulo, (Window) tela);
        } else if (tela instanceof JInternalFrame) {
            embutirFrameInterno(titulo, (JInternalFrame) tela);
        } else if (tela instanceof JComponent) {
            embutirPainel(titulo, (JComponent) tela);
        } else {
            abrirDoJeitoAntigo(titulo, tela);
        }
    }

    /** JFrame / JDialog: move o conteúdo da janela para a aba. */
    private void embutirJanela(String titulo, Window janela) {
        if (janela.isVisible()) janela.setVisible(false);

        // Fechar a tela nunca pode encerrar o sistema inteiro
        if (janela instanceof JFrame) {
            JFrame f = (JFrame) janela;
            int op = f.getDefaultCloseOperation();
            if (op == JFrame.EXIT_ON_CLOSE || op == JFrame.HIDE_ON_CLOSE) {
                f.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            }
        } else if (janela instanceof JDialog) {
            JDialog d = (JDialog) janela;
            if (d.getDefaultCloseOperation() == JDialog.HIDE_ON_CLOSE) {
                d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
            }
        }

        JRootPane conteudo = ((RootPaneContainer) janela).getRootPane();
        adicionarAba(titulo, conteudo, () -> {
            if (!janela.isDisplayable()) {
                removerAba(conteudo);
                return;
            }
            // a própria tela pode perguntar "deseja salvar?" e cancelar
            janela.dispatchEvent(new WindowEvent(janela, WindowEvent.WINDOW_CLOSING));
            if (janela.isDisplayable() && janela.getWindowListeners().length <= 1) {
                janela.dispose(); // tela sem tratamento de fechamento
            }
        });

        // Deixa a janela "ativa" (sem aparecer) para receber o aviso de fechamento
        janela.addNotify();
        janela.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                removerAba(conteudo);
            }
        });
    }

    /** JInternalFrame: move o conteúdo do frame interno para a aba. */
    private void embutirFrameInterno(String titulo, JInternalFrame frame) {
        if (frame.getDefaultCloseOperation() == WindowConstants.HIDE_ON_CLOSE) {
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        }
        JRootPane conteudo = frame.getRootPane();
        frame.addInternalFrameListener(new javax.swing.event.InternalFrameAdapter() {
            @Override
            public void internalFrameClosed(javax.swing.event.InternalFrameEvent e) {
                removerAba(conteudo);
            }
        });
        adicionarAba(titulo, conteudo, () -> {
            frame.doDefaultCloseAction();
            if (!frame.isClosed() && frame.getDefaultCloseOperation() == WindowConstants.DO_NOTHING_ON_CLOSE
                    && frame.getInternalFrameListeners().length <= 1) {
                frame.dispose();
            }
            if (frame.isClosed()) removerAba(conteudo);
        });
    }

    /** JPanel / JComponent: o próprio painel vai para a aba. */
    private void embutirPainel(String titulo, JComponent painel) {
        painel.setVisible(true);
        adicionarAba(titulo, painel, () -> removerAba(painel));
    }

    /** Tipo desconhecido: tenta chamar setVisible(true), como era antes. */
    private void abrirDoJeitoAntigo(String titulo, Object tela) {
        try {
            tela.getClass().getMethod("setVisible", boolean.class).invoke(tela, true);
        } catch (NoSuchMethodException e) {
            // a própria classe já se exibe sozinha (ex.: no construtor)
        } catch (Exception e) {
            mostrarErroAbertura(titulo, e);
        }
    }

    private void adicionarAba(String titulo, JComponent conteudo, Runnable aoFechar) {
        conteudo.setFocusCycleRoot(true);
        abas.addTab(titulo, conteudo);
        int indice = abas.indexOfComponent(conteudo);
        abas.setTabComponentAt(indice, criarCabecalhoAba(titulo, conteudo));
        abas.setToolTipTextAt(indice, titulo);
        fechamentoDasAbas.put(conteudo, aoFechar);
        abas.setSelectedIndex(indice);

        SwingUtilities.invokeLater(() -> {
            FocusTraversalPolicy politica = conteudo.getFocusTraversalPolicy();
            Component primeiro = politica == null ? null : politica.getDefaultComponent(conteudo);
            if (primeiro != null) primeiro.requestFocusInWindow();
        });
    }

    private JComponent criarCabecalhoAba(String titulo, Component conteudo) {
        JPanel cab = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        cab.setOpaque(false);

        JLabel lbl = new JLabel(titulo);
        lbl.setFont(new Font(FONTE, Font.PLAIN, 13));
        lbl.setBorder(new EmptyBorder(0, 2, 0, 8));

        JButton fechar = new JButton("\u00D7"); // ×
        fechar.setFont(new Font(FONTE, Font.BOLD, 14));
        fechar.setForeground(TEXTO_SUAVE);
        fechar.setToolTipText("Fechar (Ctrl+W)");
        fechar.setBorder(new EmptyBorder(0, 4, 0, 4));
        fechar.setContentAreaFilled(false);
        fechar.setFocusable(false);
        fechar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        fechar.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { fechar.setForeground(new Color(200, 40, 40)); }
            @Override public void mouseExited(MouseEvent e)  { fechar.setForeground(TEXTO_SUAVE); }
        });
        fechar.addActionListener(e -> fecharAba(conteudo));

        cab.add(lbl);
        cab.add(fechar);
        return cab;
    }

    /** Pede para a tela fechar (ela pode perguntar "deseja salvar?" e cancelar). */
    private void fecharAba(Component conteudo) {
        Runnable aoFechar = fechamentoDasAbas.get(conteudo);
        if (aoFechar != null) {
            aoFechar.run();
        } else {
            removerAba(conteudo);
        }
    }

    private void fecharAbaAtual() {
        int i = abas.getSelectedIndex();
        if (i > 0) fecharAba(abas.getComponentAt(i));
    }

    private void fecharTodasAsAbas() {
        for (int i = abas.getTabCount() - 1; i > 0; i--) {
            fecharAba(abas.getComponentAt(i));
        }
    }

    private void removerAba(Component conteudo) {
        fechamentoDasAbas.remove(conteudo);
        int i = abas.indexOfComponent(conteudo);
        if (i > 0) abas.removeTabAt(i);
    }

    /** F1 a F4 só abrem programas quando o usuário está na aba Início. */
    private boolean atalhoLiberado() {
        AWTEvent evento = EventQueue.getCurrentEvent();
        return !(evento instanceof KeyEvent) || abas.getSelectedIndex() == 0;
    }

    private void mostrarErroAbertura(String tela, Exception e) {
        e.printStackTrace();
        JOptionPane.showMessageDialog(this, "Erro ao abrir " + tela + ": " + e.getMessage(),
                "Erro", JOptionPane.ERROR_MESSAGE);
    }

    // =========================================================================
    // IMPORTADORES (carregados por reflexão, como no original)
    // =========================================================================
    private void executarImportadorProdutos() {
        executarImportador("ImportadorProdutos", "produtos");
    }

    /** Importação de clientes do MSSQL (tabela Cadastro) para o MySQL: grava dados, por isso exige administrador. */
    private void executarImportadorClientes() {
        executarComAutorizacaoAdmin("Importar Clientes (MSSQL)",
                admin -> abrirEmAba("Importar Clientes", ImportarClientes::new));
    }

    private void executarImportador(String nomeClasse, String descricao) {
        new Thread(() -> {
            String[] pacotes = {"visao.", "util.", "controller.", "servico.", ""};
            Class<?> clazz = null;
            for (String pacote : pacotes) {
                try {
                    clazz = Class.forName(pacote + nomeClasse);
                    break;
                } catch (ClassNotFoundException ignored) { }
            }

            if (clazz == null) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                        "A classe '" + nomeClasse + "' não foi encontrada em nenhum pacote.\n"
                      + "Verifique se o arquivo " + nomeClasse + ".java existe no projeto.",
                        "Erro de Execução", JOptionPane.ERROR_MESSAGE));
                return;
            }

            try {
                clazz.getMethod("main", String[].class).invoke(null, (Object) new String[]{});
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                        "Erro ao executar a importação de " + descricao + ": " + e.getMessage(),
                        "Erro de Importação", JOptionPane.ERROR_MESSAGE));
            }
        }).start();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) { }
            new TelaMenuPrincipal().setVisible(true);
        });
    }
}
