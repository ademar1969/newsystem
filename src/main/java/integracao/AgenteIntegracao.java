package integracao;

import integracao.Modelos.ProdutoLocal;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * AGENTE DE INTEGRACAO (filial -> servidor externo MSSQL)
 * =======================================================
 * Usa a rotina de integracao que ja existe, de tempos em tempos, sem precisar abrir o modulo:
 *
 *  VENDAS     faturamento (resultados) - a cada ciclo regrava hoje e os 2 dias anteriores;
 *             uma vez por dia regrava os DIAS_FATURAMENTO dias (rotina completa de sempre).
 *  PRODUTOS   SO os novos e os que tiveram QUALQUER alteracao de cadastro:
 *             descricao, unidade, preco de venda, preco com margem, custo, margem, NCM, EAN,
 *             codigo, grupo, CFOP  (comparando com o que ja foi enviado - tabela int_produto_enviado).
 *  ESTOQUE    NUNCA: cada loja (matriz e filiais) tem o seu estoque. O agente nao envia saldo,
 *             nao mexe no INT_ESTOQUE e nao envia movimentos/transferencias.
 *  1x por dia o cadastro completo (acerta produtos excluidos), tambem sem estoque.
 *
 * Se o servidor externo nao responder, nada e marcado como enviado: vai tudo no proximo ciclo.
 * Varios computadores na mesma filial: so um envia por vez (GET_LOCK no MySQL).
 */
public final class AgenteIntegracao {

    public static final String ARQUIVO = "agente_integracao.properties";

    private AgenteIntegracao() { }

    // ==================================================================
    // CONFIGURACAO
    // ==================================================================

    public static final class Config {
        public boolean automatico = false;
        public int intervaloMin = 10;
        public boolean enviarVendas = true;

        public static File arquivo() {
            File pasta;
            try { pasta = util.Conexao.pastaDoSistema(); } catch (Throwable t) { pasta = null; }
            if (pasta == null) pasta = new File(System.getProperty("user.dir"));
            return new File(pasta, ARQUIVO);
        }

        public static Config carregar() {
            Config c = new Config();
            File f = arquivo();
            if (!f.isFile()) return c;
            Properties p = new Properties();
            try (InputStream in = new FileInputStream(f)) { p.load(in); } catch (Exception e) { return c; }
            c.automatico = "true".equalsIgnoreCase(p.getProperty("AUTOMATICO", "false").trim());
            c.enviarVendas = !"false".equalsIgnoreCase(p.getProperty("ENVIAR_VENDAS", "true").trim());
            try { c.intervaloMin = Math.max(2, Math.min(1440, Integer.parseInt(p.getProperty("INTERVALO_MIN", "10").trim()))); }
            catch (Exception ignored) { }
            return c;
        }

        public void salvar() throws Exception {
            Properties p = new Properties();
            p.setProperty("AUTOMATICO", String.valueOf(automatico));
            p.setProperty("INTERVALO_MIN", String.valueOf(intervaloMin));
            p.setProperty("ENVIAR_VENDAS", String.valueOf(enviarVendas));
            try (OutputStream out = new FileOutputStream(arquivo())) {
                p.store(out, "Agente de Integracao (filial -> servidor MSSQL)");
            }
        }
    }

    // ==================================================================
    // SITUACAO / LOG
    // ==================================================================

    public static final class Situacao {
        public Date inicio, fim;
        public boolean ok;
        public String erro = "";
        public int produtosNovos, produtosAlterados, diasVendas;
        public boolean completo;
        public final List<String> linhas = new ArrayList<>();

        public String resumo() {
            if (inicio == null) return "Ainda nao enviou nesta sessao.";
            String quando = new SimpleDateFormat("dd/MM HH:mm").format(fim != null ? fim : inicio);
            if (!ok) return quando + ": FALHOU - " + erro;
            return quando + ": " + (completo ? "cadastro completo do dia; " : "")
                    + produtosNovos + " produto(s) novo(s), " + produtosAlterados + " alterado(s), "
                    + diasVendas + " dia(s) de vendas (estoque nao e enviado).";
        }
    }

    private static final LinkedList<String> LOG = new LinkedList<>();
    private static final List<Consumer<String>> OUVINTES = new CopyOnWriteArrayList<>();
    private static volatile Situacao ultima;
    private static volatile String diaCompleto = "";

    public static void log(String m) {
        String linha = new SimpleDateFormat("dd/MM HH:mm:ss").format(new Date()) + "  " + m;
        System.out.println("[Integracao] " + linha);
        synchronized (LOG) {
            LOG.add(linha);
            while (LOG.size() > 500) LOG.removeFirst();
        }
        for (Consumer<String> o : OUVINTES) { try { o.accept(linha); } catch (Exception ignored) { } }
    }

    public static List<String> historico() { synchronized (LOG) { return new ArrayList<>(LOG); } }

    public static void ouvir(Consumer<String> o) { OUVINTES.add(o); }

    public static void pararDeOuvir(Consumer<String> o) { OUVINTES.remove(o); }

    public static Situacao ultimaSituacao() { return ultima; }

    // ==================================================================
    // AGENDAMENTO
    // ==================================================================

    private static ScheduledExecutorService agenda;
    private static ScheduledFuture<?> tarefa;

    public static synchronized void iniciarSeConfigurado() {
        Config c = Config.carregar();
        if (c.automatico) iniciar(c);
    }

    public static synchronized void iniciar(Config c) {
        parar();
        if (agenda == null) {
            agenda = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "agente-integracao");
                t.setDaemon(true);
                return t;
            });
        }
        tarefa = agenda.scheduleWithFixedDelay(() -> {
            try {
                executar(false);
            } catch (Throwable t) {
                log("Erro no envio automatico: " + msg(t));
            }
        }, 1, c.intervaloMin, TimeUnit.MINUTES);
        log("Agente de integracao ligado: envia a cada " + c.intervaloMin + " min.");
    }

    public static synchronized void parar() {
        if (tarefa != null) {
            tarefa.cancel(false);
            tarefa = null;
            log("Agente de integracao desligado.");
        }
    }

    public static synchronized boolean ligado() { return tarefa != null && !tarefa.isCancelled(); }

    // ==================================================================
    // EXECUCAO
    // ==================================================================

    private static final Object EXECUTANDO = new Object();

    /**
     * Um ciclo de envio.
     * @param forcarCompleto true = sincronizacao completa agora (produtos todos + 60 dias de vendas)
     */
    public static Situacao executar(boolean forcarCompleto) throws Exception {
        synchronized (EXECUTANDO) {
            Situacao s = new Situacao();
            s.inicio = new Date();
            Config cfg = Config.carregar();
            IntegracaoService svc = new IntegracaoService();
            try {
                ConfigIntegracao.carregar();
                try { svc.aplicarFilialDoBanco(); } catch (Exception ignored) { }
                if (ConfigIntegracao.FILIAL <= 0) throw new Exception("Filial nao configurada (integracao.properties / modulo Integracao).");
                String hoje = LocalDate.now().toString();
                boolean completo = forcarCompleto || !hoje.equals(diaCompleto);

                try (Connection c = svc.local().conexao()) {
                    garantirEstrutura(c);
                    if (!travar(c)) {
                        s.ok = true;
                        s.linhas.add("Outro computador desta filial esta enviando agora: este ciclo foi pulado.");
                        log(s.linhas.get(0));
                        s.fim = new Date();
                        return s;
                    }
                    try {
                        // 1.10.1: FILIAL recebe primeiro o cadastro atualizado pela matriz (estoque desta loja nao muda)
                        if (ConfigIntegracao.FILIAL != 1) {
                            try {
                                String r = svc.receberCadastroDaMatriz();
                                if (r != null) s.linhas.add(r);
                            } catch (Exception e) {
                                s.linhas.add("ERRO ao receber o cadastro da matriz: " + msg(e).replace('\n', ' '));
                            }
                        }
                        // 1.16.4: usuarios a cada ciclo - a matriz envia, a filial recebe (senha trocada na matriz vale na filial)
                        try {
                            if (ConfigIntegracao.FILIAL == 1) {
                                s.linhas.add("Usuarios enviados para as filiais: " + svc.enviarUsuarios() + ".");
                            } else {
                                int[] u = svc.receberUsuarios();
                                if (u[0] + u[1] > 0) s.linhas.add("Usuarios recebidos da matriz: " + u[0] + " novo(s), " + u[1] + " atualizado(s).");
                            }
                        } catch (Exception e) {
                            s.linhas.add("ERRO nos usuarios: " + msg(e).replace('\n', ' '));
                        }
                        // 1.17.0: clientes nos dois sentidos (por CPF/CNPJ; vale a alteracao mais recente)
                        s.linhas.addAll(svc.sincronizarClientes());
                        // 1.18.0: dados e logo da empresa para o aplicativo da nuvem (so quando mudam)
                        String emp = EmpresaIntegracao.sincronizar(svc);
                        if (emp != null) s.linhas.add(emp);
                        // 1.19.0: equipamentos controlados (comodato) para o Painel, com o endereço do cliente (so quando mudam)
                        String equip = EquipamentosIntegracao.sincronizar(svc);
                        if (equip != null) s.linhas.add(equip);
                        // 1.34.0: Manufatura (fabrica de cerveja) para consulta no Painel (so quando muda; so lojas que usam)
                        String fab = ManufaturaIntegracao.sincronizar(svc);
                        if (fab != null) s.linhas.add(fab);
                        // 1.37.0: compras em aberto do crediario para a tela Crediario do Painel (so quando muda)
                        String cred = CrediarioIntegracao.sincronizar(svc);
                        if (cred != null) s.linhas.add(cred);
                        // 1.33.0: inventario (contagem) feito no Painel de Gestao -> estoque desta loja + saldo de volta no Painel
                        try {
                            s.linhas.addAll(svc.sincronizarInventarios());
                        } catch (Exception e) {
                            String m = msg(e).replace('\n', ' ');
                            // Painel ainda sem inventario (versao anterior a 1.16.0): nada a fazer
                            if (!m.contains("Operação desconhecida")) s.linhas.add("ERRO no inventário do Painel: " + m);
                        }
                        enviarProdutos(svc, c, completo, s);
                        if (cfg.enviarVendas) enviarVendas(svc, completo, s);
                        // estoque, movimentos e transferencias NAO sao enviados (cada loja tem o seu estoque)
                        if (completo) {
                            diaCompleto = hoje;
                            s.completo = true;
                        }
                    } finally {
                        destravar(c);
                    }
                }
                s.ok = true;
            } catch (Exception e) {
                s.ok = false;
                s.erro = msg(e).replace('\n', ' ');
            }
            s.fim = new Date();
            ultima = s;
            log(s.resumo());
            for (String l : s.linhas) log("  " + l);
            return s;
        }
    }

    /** Apaga o controle do que ja foi enviado: no proximo ciclo todos os produtos sao reenviados. */
    public static void reenviarTodos() throws Exception {
        IntegracaoService svc = new IntegracaoService();
        try (Connection c = svc.local().conexao()) {
            garantirEstrutura(c);
            try (Statement st = c.createStatement()) { st.executeUpdate("DELETE FROM int_produto_enviado"); }
        }
        diaCompleto = "";
        log("Controle de envio apagado: todos os produtos serao reenviados.");
    }

    // ---------------------------------------------------------------- produtos

    private static void enviarProdutos(IntegracaoService svc, Connection c, boolean completo, Situacao s) throws Exception {
        List<ProdutoLocal> produtos = svc.local().listarProdutos();
        Map<Integer, String> enviados = new HashMap<>();   // controle -> impressao digital do cadastro
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT CONTROLE, HASH_CADASTRO FROM int_produto_enviado")) {
            while (rs.next()) enviados.put(rs.getInt(1), rs.getString(2));
        }

        if (completo || enviados.isEmpty()) {
            // cadastro completo (desativa no servidor os produtos que sairam desta filial) - SEM estoque
            svc.integrador().enviarCadastroProdutos(produtos, true);
            svc.integrador().log("PRODUTOS", produtos.size(), true, "Agente: cadastro completo (sem estoque)");
            gravarEnviados(c, produtos);
            for (ProdutoLocal p : produtos) {
                String antes = enviados.get(p.controle);
                if (antes == null) s.produtosNovos++;
                else if (!antes.equals(hash(p))) s.produtosAlterados++;
            }
            s.linhas.add("Cadastro completo de produtos: " + produtos.size() + " produto(s) (estoque nao enviado).");
            return;
        }

        List<ProdutoLocal> mudaram = new ArrayList<>();
        for (ProdutoLocal p : produtos) {
            String antes = enviados.get(p.controle);
            if (antes == null) { mudaram.add(p); s.produtosNovos++; }
            else if (!hash(p).equals(antes)) { mudaram.add(p); s.produtosAlterados++; }
        }
        if (!mudaram.isEmpty()) {
            svc.integrador().enviarCadastroProdutos(mudaram, false);
            gravarEnviados(c, mudaram);
            svc.integrador().log("PRODUTOS", mudaram.size(), true, "Agente: " + s.produtosNovos + " novo(s), "
                    + s.produtosAlterados + " alterado(s)");
            int mostrados = 0;
            for (ProdutoLocal p : mudaram) {
                if (mostrados++ >= 15) { s.linhas.add("... e mais " + (mudaram.size() - 15) + " produto(s)."); break; }
                s.linhas.add((enviados.containsKey(p.controle) ? "Alterado: " : "Novo: ") + p.chave + " - " + p.descricao);
            }
        }
    }

    /** Impressao digital do cadastro (sem nada de estoque). */
    static String hash(ProdutoLocal p) {
        String base = String.join("|", p.chave, p.codigoProduto, p.ean, p.descricao.trim(), p.unidade, p.ncm, p.cfop, p.grupo.trim(),
                num(p.preco, 2), num(p.precoMargem, 2), num(p.custo, 4), num(p.margem, 2))
                + (p.ativo ? "" : "|INATIVO");   // 1.9.7: inativar/reativar também é alteração (ativo não muda o hash antigo)
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest(base.getBytes(StandardCharsets.UTF_8))) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(base.hashCode());
        }
    }

    private static String num(BigDecimal v, int casas) { return v == null ? "-" : v.setScale(casas, RoundingMode.HALF_UP).toPlainString(); }

    private static void gravarEnviados(Connection c, List<ProdutoLocal> l) throws SQLException {
        String sql = "INSERT INTO int_produto_enviado (CONTROLE, CHAVE, HASH_CADASTRO, DATA_ENVIO) VALUES (?,?,?,NOW()) "
                + "ON DUPLICATE KEY UPDATE CHAVE=VALUES(CHAVE), HASH_CADASTRO=VALUES(HASH_CADASTRO), DATA_ENVIO=NOW()";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int n = 0;
            for (ProdutoLocal p : l) {
                ps.setInt(1, p.controle);
                ps.setString(2, p.chave.length() > 60 ? p.chave.substring(0, 60) : p.chave);
                ps.setString(3, hash(p));
                ps.addBatch();
                if (++n % 500 == 0) ps.executeBatch();
            }
            ps.executeBatch();
        }
    }

    // ---------------------------------------------------------------- vendas

    private static void enviarVendas(IntegracaoService svc, boolean completo, Situacao s) throws Exception {
        if (completo) {
            s.diasVendas = svc.sincronizarFaturamento();   // rotina de sempre: DIAS_FATURAMENTO dias
            s.linhas.add("Vendas: ultimos " + ConfigIntegracao.DIAS_FATURAMENTO + " dias regravados.");
            try { s.linhas.add("Vendas com itens e nota: " + svc.sincronizarVendas()); }
            catch (Exception e) { s.linhas.add("Vendas com itens e nota: ERRO " + e.getMessage()); }
            return;
        }
        LocalDate inicio = LocalDate.now().minusDays(2);
        RepositorioFilial.ResultadoFaturamento r = svc.local().resumoFaturamento(inicio);
        int dias = 0;
        for (Modelos.FaturamentoDia f : r.dias.values()) if (f.qtdVendas > 0) dias++;
        svc.integrador().gravarFaturamento(r, inicio);
        s.diasVendas = dias;
        // vendas (cabecalho, itens com preco de tabela, nota e chave) dos mesmos dias
        try { svc.integrador().gravarVendas(inicio, svc.local().lerVendas(inicio)); }
        catch (Exception e) { s.linhas.add("Vendas com itens e nota: ERRO " + e.getMessage()); }
    }

    // ---------------------------------------------------------------- banco local

    private static volatile boolean estruturaOk;

    private static void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS int_produto_enviado ("
                    + " CONTROLE INT NOT NULL PRIMARY KEY,"
                    + " CHAVE VARCHAR(60) NOT NULL,"
                    + " HASH_CADASTRO CHAR(40) NOT NULL,"
                    + " DATA_ENVIO DATETIME NOT NULL"
                    + ") ENGINE=InnoDB");
        }
        estruturaOk = true;
    }

    private static boolean travar(Connection c) {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT GET_LOCK('newsystem_agente_integracao', 0)")) {
            return rs.next() && rs.getInt(1) == 1;
        } catch (Exception e) {
            return true;
        }
    }

    private static void destravar(Connection c) {
        try (Statement st = c.createStatement()) { st.execute("SELECT RELEASE_LOCK('newsystem_agente_integracao')"); } catch (Exception ignored) { }
    }

    static String msg(Throwable t) { return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(); }
}
