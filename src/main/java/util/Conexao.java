package util;

import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * UNICA fonte da conexao com o MySQL do sistema: o arquivo configuracao.xml.
 *
 *   <configuracao>
 *     <banco>
 *       <servidor>192.168.0.10</servidor>   (ou <host>)
 *       <porta>3306</porta>
 *       <nome>newsystem</nome>
 *       <usuario>root</usuario>
 *       <senha>...</senha>
 *     </banco>
 *   </configuracao>
 *
 * Onde o arquivo e procurado (o primeiro que existir):
 *   1. -Dnewsystem.config=C:\caminho\configuracao.xml  (ou variavel de ambiente NEWSYSTEM_CONFIG)
 *   2. pasta do NewSystemV1.jar (instalacao no cliente)
 *   3. pasta raiz do projeto (desenvolvimento: target/classes -> ../..)
 *   4. pasta atual (de onde o sistema foi iniciado)
 *
 * Antes, cada tela lia o arquivo pela "pasta atual" e varias so entendiam a tag <host>:
 * com <servidor> o host ficava vazio e o driver conectava em localhost. Agora todas usam esta classe.
 */
public class Conexao {

    public static final String NOME_ARQUIVO = "configuracao.xml";

    private static String servidor = "127.0.0.1";
    private static String porta = "3306";
    private static String nomeBanco = "newsystem";
    private static String usuario = "root";
    private static String senha = "";
    private static String parametrosExtras = "";
    private static File arquivo;           // null = nao encontrado
    private static long arquivoModificado;
    private static String erroLeitura;     // problema ao ler o XML (mostrado no erro de conexao)

    static {
        carregar();
    }

    private Conexao() { }

    // =====================================================================
    // LEITURA
    // =====================================================================

    /** Le (de novo) o configuracao.xml. Chamado sozinho quando o arquivo muda. */
    public static synchronized void carregar() {
        servidor = "127.0.0.1";
        porta = "3306";
        nomeBanco = "newsystem";
        usuario = "root";
        senha = "";
        parametrosExtras = "";
        erroLeitura = null;
        arquivo = localizarArquivo();
        if (arquivo == null) {
            erroLeitura = NOME_ARQUIVO + " NÃO ENCONTRADO. Procurado em:" + descricaoBusca();
            System.err.println("[Conexao] " + erroLeitura);
            return;
        }
        arquivoModificado = arquivo.lastModified();
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setExpandEntityReferences(false);
            Document doc = f.newDocumentBuilder().parse(arquivo);
            doc.getDocumentElement().normalize();
            NodeList nl = doc.getElementsByTagName("banco");
            Element b = nl.getLength() > 0 ? (Element) nl.item(0) : doc.getDocumentElement();

            String host = tag(b, "servidor", "host", "ip", "server");
            if (!host.isEmpty()) servidor = host;
            // "servidor:3307" tambem e aceito
            if (servidor.matches("[^:]+:\\d+")) {
                int i = servidor.lastIndexOf(':');
                porta = servidor.substring(i + 1);
                servidor = servidor.substring(0, i);
            }
            String p = tag(b, "porta", "port").replaceAll("[^0-9]", "");
            if (!p.isEmpty()) porta = p;
            String n = tag(b, "nome", "banco", "database", "base");
            if (!n.isEmpty()) nomeBanco = n;
            String u = tag(b, "usuario", "user");
            if (!u.isEmpty()) usuario = u;
            senha = tagSemTrim(b, "senha", "password");
            parametrosExtras = tag(b, "parametros");
            System.out.println("[Conexao] " + NOME_ARQUIVO + " em uso: " + arquivo.getAbsolutePath()
                    + " -> " + servidor + ":" + porta + "/" + nomeBanco + " (usuário " + usuario + ")");
        } catch (Exception e) {
            erroLeitura = "Erro ao ler " + arquivo.getAbsolutePath() + ": " + e.getMessage();
            System.err.println("[Conexao] " + erroLeitura);
        }
    }

    /** Recarrega se o arquivo foi alterado (ex.: tecnico corrigiu o IP sem fechar o sistema). */
    private static synchronized void recarregarSeMudou() {
        if (arquivo == null) {
            if (localizarArquivo() != null) carregar();
            return;
        }
        if (!arquivo.isFile() || arquivo.lastModified() != arquivoModificado) carregar();
    }

    private static String tag(Element e, String... nomes) {
        String v = tagSemTrim(e, nomes);
        return v == null ? "" : v.trim();
    }

    private static String tagSemTrim(Element e, String... nomes) {
        for (String nome : nomes) {
            NodeList nl = e.getElementsByTagName(nome);
            if (nl.getLength() > 0 && nl.item(0).getTextContent() != null) {
                String v = nl.item(0).getTextContent();
                if (!v.trim().isEmpty()) return v.trim();
            }
        }
        return "";
    }

    // =====================================================================
    // LOCALIZACAO DO ARQUIVO
    // =====================================================================

    /** Locais procurados, em ordem de prioridade. */
    public static List<File> candidatos() {
        List<File> l = new ArrayList<>();
        String prop = System.getProperty("newsystem.config");
        if (prop == null || prop.trim().isEmpty()) prop = System.getenv("NEWSYSTEM_CONFIG");
        if (prop != null && !prop.trim().isEmpty()) {
            File f = new File(prop.trim());
            adicionar(l, f.isDirectory() ? new File(f, NOME_ARQUIVO) : f);
        }
        File pasta = pastaDoSistema();
        if (pasta != null) {
            adicionar(l, new File(pasta, NOME_ARQUIVO));
            // desenvolvimento: .../target/classes -> raiz do projeto
            File p = pasta;
            for (int i = 0; i < 2 && p != null; i++) {
                p = p.getParentFile();
                if (p != null) adicionar(l, new File(p, NOME_ARQUIVO));
            }
        }
        adicionar(l, new File(System.getProperty("user.dir", "."), NOME_ARQUIVO));
        return l;
    }

    public static File localizarArquivo() {
        for (File f : candidatos()) if (f.isFile()) return f;
        return null;
    }

    private static String descricaoBusca() {
        StringBuilder sb = new StringBuilder();
        for (File f : candidatos()) sb.append("\n   ").append(f.getAbsolutePath());
        return sb.toString();
    }

    private static void adicionar(List<File> lista, File f) {
        File a = f.getAbsoluteFile();
        for (File x : lista) if (x.getAbsolutePath().equalsIgnoreCase(a.getAbsolutePath())) return;
        lista.add(a);
    }

    /**
     * Pasta onde esta o NewSystemV1.jar (ou target/classes no desenvolvimento).
     * Funciona tambem no jar do Spring Boot (jar:file:/C:/sistema/NewSystemV1.jar!/BOOT-INF/classes!/).
     */
    public static File pastaDoSistema() {
        try {
            java.net.URL u = Conexao.class.getProtectionDomain().getCodeSource().getLocation();
            String s = java.net.URLDecoder.decode(u.toString(), "UTF-8");
            if (s.startsWith("jar:")) s = s.substring(4);
            if (s.startsWith("nested:")) s = s.substring(7);
            int ex = s.indexOf("!/");
            if (ex >= 0) s = s.substring(0, ex);
            if (s.endsWith("/!")) s = s.substring(0, s.length() - 2);
            if (s.startsWith("file:")) s = s.substring(5);
            // file:/C:/... -> C:/...
            if (s.matches("^/[A-Za-z]:.*")) s = s.substring(1);
            File f = new File(s);
            if (f.isFile()) return f.getParentFile();
            if (f.isDirectory()) return f;
        } catch (Exception ignorado) { }
        return null;
    }

    // =====================================================================
    // CONEXAO
    // =====================================================================

    public static String getUrl() {
        recarregarSeMudou();
        String url = "jdbc:mysql://" + servidor + ":" + porta + "/" + nomeBanco
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=10000";
        if (!parametrosExtras.isEmpty()) url += (parametrosExtras.startsWith("&") ? "" : "&") + parametrosExtras;
        return url;
    }

    public static String getServidor() { recarregarSeMudou(); return servidor; }
    public static String getPorta() { recarregarSeMudou(); return porta; }
    public static String getNomeBanco() { recarregarSeMudou(); return nomeBanco; }
    public static String getUsuario() { recarregarSeMudou(); return usuario; }
    public static String getSenha() { recarregarSeMudou(); return senha; }

    /** Arquivo em uso (null = nao encontrado). */
    public static File getArquivo() { recarregarSeMudou(); return arquivo; }

    /** Texto curto para barra de status / "Sobre": servidor:porta/banco e o arquivo. */
    public static String descricao() {
        recarregarSeMudou();
        if (arquivo == null) return "configuracao.xml NÃO ENCONTRADO";
        return servidor + ":" + porta + "/" + nomeBanco + "  (" + arquivo.getAbsolutePath() + ")";
    }

    public static Connection getConexao() throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("Driver JDBC do MySQL não encontrado!", e);
        }
        String url = getUrl();
        try {
            return DriverManager.getConnection(url, usuario, senha);
        } catch (SQLException e) {
            throw new SQLException("Não foi possível conectar no MySQL " + servidor + ":" + porta + "/" + nomeBanco
                    + " (usuário " + usuario + ").\n"
                    + (erroLeitura != null ? erroLeitura + "\n"
                    : "Configuração lida de: " + arquivo.getAbsolutePath() + "\n")
                    + "Motivo: " + e.getMessage(), e.getSQLState(), e.getErrorCode(), e);
        }
    }
}
