package implantacao;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * IMPLANTACAO DO SISTEMA DO ZERO (banco MySQL "newsystem").
 *
 * Disparada no login quando o usuario digita ADMIN / 123456 e o banco ainda nao existe,
 * nao tem as tabelas ou nao tem nenhum usuario. Conecta no MySQL com o usuario/senha do configuracao.xml e:
 *   1. cria o banco newsystem (se nao existir);
 *   2. cria todas as tabelas e triggers que faltarem (CREATE ... IF NOT EXISTS: nunca apaga nada);
 *   3. em tabelas VAZIAS, grava os dados iniciais:
 *        - usuario ADMIN (senha 123456, perfil 1 = administrador)
 *        - PRODUTO TESTE DE IMPLANTACAO com estoque 100 (e o movimento SALDO_INICIAL no Kardex)
 *        - cliente 1 = CONSUMIDOR FINAL (o PDV usa o cliente 1 como consumidor padrao)
 *        - numeracao NF-e (55) e NFC-e (65), serie 1, comecando do 1
 *        - empresa provisoria (CNPJ 00000000000000), trocada pelo cadastro do primeiro acesso
 * Com o banco ja implantado e com usuarios, nada disso roda: ADMIN/123456 vira um login comum.
 */
public final class Implantacao {

    public static final String USUARIO_ADMIN = "ADMIN";
    public static final String SENHA_ADMIN = "123456";
    /** Usuario/senha do MySQL usados para criar o banco. */
    public static final String DB_USUARIO = "root";
    public static final String DB_SENHA = "100219";
    public static final String DB_NOME_PADRAO = "newsystem";
    /** CNPJ da empresa provisoria, ate o cadastro do primeiro acesso. */
    public static final String CNPJ_PROVISORIO = "00000000000000";
    public static final String FILIAL_PADRAO = "1";
    public static final String PRODUTO_TESTE = "PRODUTO TESTE DE IMPLANTACAO";

    private static final String ARQUIVO_CONFIG = "configuracao.xml";

    private Implantacao() { }

    // ==================================================================
    // configuracao.xml
    // ==================================================================

    /** Servidor do banco lido do configuracao.xml (ou o padrao). */
    public static final class Servidor {
        public String host = "127.0.0.1";
        public String porta = "3306";
        public String banco = DB_NOME_PADRAO;

        String urlSemBanco() {
            return "jdbc:mysql://" + host + ":" + porta + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
                    + "&connectTimeout=8000&characterEncoding=UTF-8";
        }

    }

    /**
     * Cria o configuracao.xml (127.0.0.1:3306, newsystem, root/100219) se ele nao existir.
     * Chamar ANTES de qualquer conexao: varias telas leem esse arquivo direto.
     */
    public static void garantirConfiguracaoXml() {
        // Procura nos mesmos lugares do util.Conexao (pasta do .jar, raiz do projeto, pasta atual).
        // Antes olhava so a "pasta atual": iniciando por um atalho com outra pasta, criava um
        // configuracao.xml NOVO apontando para 127.0.0.1 e o sistema deixava de achar o servidor.
        if (util.Conexao.localizarArquivo() != null) return;
        File pasta = util.Conexao.pastaDoSistema();
        File f = pasta != null ? new File(pasta, ARQUIVO_CONFIG) : new File(ARQUIVO_CONFIG);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<configuracao>\n"
                + "    <banco>\n"
                + "        <servidor>127.0.0.1</servidor>\n"
                + "        <porta>3306</porta>\n"
                + "        <nome>" + DB_NOME_PADRAO + "</nome>\n"
                + "        <usuario>" + DB_USUARIO + "</usuario>\n"
                + "        <senha>" + DB_SENHA + "</senha>\n"
                + "    </banco>\n"
                + "</configuracao>\n";
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(xml);
            System.out.println("[Implantacao] configuracao.xml criado em " + f.getAbsolutePath());
            util.Conexao.carregar();
        } catch (Exception e) {
            System.err.println("[Implantacao] Nao foi possivel criar configuracao.xml: " + e.getMessage());
        }
    }

    public static Servidor lerServidor() {
        Servidor s = new Servidor();
        s.host = util.Conexao.getServidor();
        s.porta = util.Conexao.getPorta();
        s.banco = util.Conexao.getNomeBanco();
        return s;
    }

    private static String tag(Element e, String nome) {
        NodeList nl = e.getElementsByTagName(nome);
        return nl.getLength() == 0 ? "" : nl.item(0).getTextContent().trim();
    }

    // ==================================================================
    // Precisa implantar?
    // ==================================================================

    /**
     * true se o banco nao existe, nao tem a tabela usuario ou ela esta vazia.
     * Lanca SQLException se nao conseguir conectar no MySQL com root/100219.
     */
    public static boolean precisaImplantar() throws SQLException {
        Servidor s = lerServidor();
        try (Connection c = conectarServidor(s)) {
            if (!existeBanco(c, s.banco)) return true;
            if (!existeTabela(c, s.banco, "usuario")) return true;
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM `" + s.banco + "`.usuario")) {
                return rs.next() && rs.getInt(1) == 0;
            }
        }
    }

    /** true se ainda nao ha empresa real cadastrada (so a provisoria, ou nenhuma). */
    public static boolean empresaPendente() {
        try (Connection c = conectarBanco();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM empresa WHERE REPLACE(REPLACE(REPLACE(cnpj,'.',''),'/',''),'-','') <> '"
                     + CNPJ_PROVISORIO + "' AND TRIM(cnpj) <> ''")) {
            return rs.next() && rs.getInt(1) == 0;
        } catch (Exception e) {
            System.err.println("[Implantacao] Nao foi possivel conferir a empresa: " + e.getMessage());
            return false;
        }
    }

    // ==================================================================
    // Execucao
    // ==================================================================

    /** O que foi feito, para mostrar ao usuario. */
    public static final class Resultado {
        public int tabelasCriadas;
        public int tabelasExistentes;
        public final List<String> dadosIniciais = new ArrayList<>();
        public String banco;
    }

    /** Cria tudo. progresso recebe mensagens curtas (pode ser null). */
    public static Resultado executar(Consumer<String> progresso) throws SQLException {
        Consumer<String> log = progresso != null ? progresso : m -> { };
        Servidor s = lerServidor();
        Resultado r = new Resultado();
        r.banco = s.banco;

        log.accept("Conectando no MySQL (" + s.host + ":" + s.porta + ")...");
        try (Connection c = conectarServidor(s)) {
            try (Statement st = c.createStatement()) {
                log.accept("Criando o banco " + s.banco + "...");
                st.execute("CREATE DATABASE IF NOT EXISTS `" + s.banco + "` DEFAULT CHARACTER SET utf8mb4");
                st.execute("USE `" + s.banco + "`");
                st.execute("SET FOREIGN_KEY_CHECKS = 0");
                try {
                    int i = 0;
                    for (String[] t : EstruturaBanco.TABELAS) {
                        i++;
                        if (existeTabela(c, s.banco, t[0])) { r.tabelasExistentes++; continue; }
                        log.accept("Criando tabela " + i + "/" + EstruturaBanco.TABELAS.length + ": " + t[0]);
                        st.execute(t[1]);
                        r.tabelasCriadas++;
                    }
                } finally {
                    st.execute("SET FOREIGN_KEY_CHECKS = 1");
                }
                for (String[] tg : EstruturaBanco.TRIGGERS) {
                    if (!existeTrigger(c, s.banco, tg[0])) {
                        log.accept("Criando trigger " + tg[0]);
                        st.execute(tg[1]);
                    }
                }
            }
            log.accept("Gravando os dados iniciais...");
            dadosIniciais(c, r);
        }
        log.accept("Implantação concluída.");
        return r;
    }

    private static void dadosIniciais(Connection c, Resultado r) throws SQLException {
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            // Empresa provisoria (usuario tem chave estrangeira para empresa)
            String cnpj = CNPJ_PROVISORIO, filial = FILIAL_PADRAO;
            if (vazia(c, "empresa")) {
                exec(c, "INSERT INTO empresa (nome_fantasia, codigo_filial, nome_filial, razao_social, cnpj) VALUES (?,?,?,?,?)",
                        "EMPRESA NAO CONFIGURADA", FILIAL_PADRAO, "MATRIZ", "EMPRESA NAO CONFIGURADA", CNPJ_PROVISORIO);
                r.dadosIniciais.add("Empresa provisória (será trocada no cadastro do primeiro acesso)");
            } else {
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT cnpj, codigo_filial FROM empresa ORDER BY id LIMIT 1")) {
                    if (rs.next()) {
                        cnpj = rs.getString(1);
                        filial = rs.getString(2) == null ? FILIAL_PADRAO : rs.getString(2);
                    }
                }
            }

            // Usuario ADMIN
            if (vazia(c, "usuario")) {
                exec(c, "INSERT INTO usuario (nome, senha, cnpj_empresa, codigo_filial, perfil_acesso, ativo) VALUES (?,?,?,?,1,1)",
                        USUARIO_ADMIN, visao.ManutencaoUsuario.gerarHash(SENHA_ADMIN.toCharArray()), cnpj, filial);
                r.dadosIniciais.add("Usuário ADMIN (senha 123456) — troque a senha em Cadastro de Usuários");
            }

            // Cliente 1 = consumidor final (o PDV usa o cliente 1 como padrao)
            if (vazia(c, "cadastro")) {
                exec(c, "INSERT INTO cadastro (id, filial, cpf_cnpj, nome, telefone, email, endereco, bairro, cidade, estado, cep, controle, status) "
                                + "VALUES (1, '000701', '', ?, '', '', 'NAO INFORMADO', 'NAO INFORMADO', 'NAO INFORMADO', '', '', 'Ativo', 'Ativo')",
                        "CONSUMIDOR FINAL");
                r.dadosIniciais.add("Cliente 1 = CONSUMIDOR FINAL (padrão do PDV)");
            }

            // Produto teste com estoque 100 + movimento no Kardex
            if (vazia(c, "produtos")) {
                int controle;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO produtos (loja, codigo_produto, descricao, preco, custo, unidade, ncm, cfop, grupo, "
                                + "estoque_minimo, estoque_maximo, saldo_estoque, estoque, data_cadastro) "
                                + "VALUES (1, 1, ?, 1.00, 0.00, 'UN', '', '5102', 'IMPLANTACAO', 0, 0, 100, 100, CURDATE())",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, PRODUTO_TESTE);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (!k.next()) throw new SQLException("produto teste sem código gerado");
                        controle = k.getInt(1);
                    }
                }
                exec(c, "INSERT INTO estoque_movimento (controle, codigo_produto, descricao, tipo, quantidade, saldo_anterior, "
                                + "saldo_posterior, documento, usuario, motivo, origem) "
                                + "VALUES (?, '1', ?, 'SALDO_INICIAL', 100, 0, 100, 'IMPLANTACAO', ?, ?, 'IMPLANTACAO')",
                        controle, PRODUTO_TESTE, USUARIO_ADMIN, "Saldo inicial da implantação do sistema");
                r.dadosIniciais.add("Produto 1 - " + PRODUTO_TESTE + " (estoque 100 UN)");
            }

            // Numeracao das notas (serie 1, proxima nota = 1)
            if (vazia(c, "controle_numeracao")) {
                exec(c, "INSERT INTO controle_numeracao (MODELO, SERIE, ULTIMO_NUMERO) VALUES ('55', 1, 0), ('65', 1, 0)");
                r.dadosIniciais.add("Numeração NF-e e NFC-e série 1, começando na nota 1");
            }
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
    }

    // ==================================================================
    // utilitarios
    // ==================================================================

    static Connection conectarServidor(Servidor s) throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("Driver JDBC do MySQL não encontrado.", e);
        }
        // Usuario e senha do configuracao.xml (root/100219 so se o arquivo nao tiver)
        String usuario = util.Conexao.getArquivo() != null ? util.Conexao.getUsuario() : DB_USUARIO;
        String senha = util.Conexao.getArquivo() != null ? util.Conexao.getSenha() : DB_SENHA;
        return DriverManager.getConnection(s.urlSemBanco(), usuario, senha);
    }

    /** Conexao normal do sistema (configuracao.xml), usada depois do login. */
    public static Connection conectarBanco() throws SQLException {
        return util.Conexao.getConexao();
    }

    private static boolean existeBanco(Connection c, String banco) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = ?")) {
            ps.setString(1, banco);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    private static boolean existeTabela(Connection c, String banco, String tabela) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?")) {
            ps.setString(1, banco);
            ps.setString(2, tabela);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    private static boolean existeTrigger(Connection c, String banco, String trigger) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = ? AND TRIGGER_NAME = ?")) {
            ps.setString(1, banco);
            ps.setString(2, trigger);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    private static boolean vazia(Connection c, String tabela) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM `" + tabela + "`")) {
            return rs.next() && rs.getInt(1) == 0;
        }
    }

    private static void exec(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            ps.executeUpdate();
        }
    }

    /** Mensagem amigavel para falha de conexao no MySQL. */
    public static String explicarErro(SQLException e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        String l = m.toLowerCase();
        Servidor s = lerServidor();
        if (l.contains("access denied"))
            return "O MySQL recusou o usuário root com a senha 100219.\nConfira a senha do root no MySQL deste servidor.";
        if (l.contains("communications link failure") || l.contains("connection refused") || l.contains("connect timed out"))
            return "Não foi possível falar com o MySQL em " + s.host + ":" + s.porta + ".\n"
                    + "Verifique se o serviço MySQL está iniciado e se o servidor/porta do configuracao.xml estão certos.";
        return m;
    }
}
