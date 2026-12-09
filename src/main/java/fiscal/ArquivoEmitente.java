package fiscal;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * ============================================================================
 *  LOCALIZACAO DO ARQUIVO DO EMITENTE (emitente.properties) - POR CLIENTE
 * ============================================================================
 *  O arquivo com o certificado A1, CSC e dados do emitente
 *  NAO fica no codigo: cada cliente (cada computador/instalacao) tem o seu.
 *  Ordem de busca (vale o PRIMEIRO que existir):
 *
 *   1. Parametro da JVM:  java -Demitente.arquivo=D:/Loja/emitente.properties -jar NewSystem.jar
 *   2. Variavel de ambiente NEWSYSTEM_EMITENTE
 *   3. Tag no configuracao.xml:  <fiscal><emitente>D:/Loja/emitente.properties</emitente></fiscal>
 *   4. C:/certificados/emitente.properties   <- local de sempre (padrao)
 *   5. C:/certificado/emitente.properties    (variacao sem o "s")
 *   6. emitente.properties na pasta do sistema (pasta do .jar)
 *   7. emitente.properties na pasta de onde o sistema foi iniciado
 *
 *  Com 1, 2 ou 3 configurado, SO aquele arquivo vale.
 *  O arquivo em uso aparece na barra de status do menu principal e na tela
 *  Cadastros > Configuracao Fiscal do Emitente.
 *  Seguranca: se o CNPJ do arquivo nao for de nenhuma empresa da tabela "empresa"
 *  deste banco, a emissao e BLOQUEADA (arquivo de outro cliente).
 * ============================================================================
 */
public final class ArquivoEmitente {

    public static final String NOME_ARQUIVO = "emitente.properties";
    public static final String PROPRIEDADE_JVM = "emitente.arquivo";
    public static final String VARIAVEL_AMBIENTE = "NEWSYSTEM_EMITENTE";
    public static final String CONFIGURACAO_XML = "configuracao.xml";
    /** Local de sempre (padrao em cada computador do cliente). */
    public static final String LOCAL_ANTIGO = "C:/certificados/emitente.properties";
    /** Variacao do nome da pasta (sem o "s"). */
    public static final String LOCAL_ANTIGO_2 = "C:/certificado/emitente.properties";

    private static volatile String ultimoLogado = null;

    /** Chaves do arquivo, na ordem em que sao gravadas pela tela de configuracao. */
    public static final String[] CHAVES = {
            "CNPJ_EMITENTE", "NOME_EMITENTE", "IE_EMITENTE", "IM", "CRT",
            "ENDERECO", "NRO", "BAIRRO", "MUNICIPIO", "COD_MUNICIPIO", "UF", "CODIGO_UF", "CEP", "FONE",
            "AMBIENTE", "CERT_PATH", "CERT_PASSWORD", "QRCODE_VERSAO", "CSC_ID", "CSC",
            "RESP_TEC_CNPJ", "RESP_TEC_CONTATO", "RESP_TEC_EMAIL", "RESP_TEC_FONE",
            "MODELO", "SERIE", "SERIE_NFE", "CFOP", "CST", "CST_ST", "CEST", "ORIGEM", "ALIQ_ICMS", "PIS_CST", "COFINS_CST",
            "TERMINAL", "NUM_CAIXA", "LOJA", "HOST", "PASTA_NFCE",
            "IMPRESSAO_NFCE", "IMPRESSORA_NFCE", "COLUNAS_CUPOM", "IMPRESSAO_NFE", "LOGO_DANFE",
            "MODALIDADE_FRETE_NFE", "JANELA_DUPLICIDADE_MIN"
    };

    private ArquivoEmitente() { }

    /** Caminho configurado explicitamente (JVM, ambiente ou configuracao.xml), ou null. */
    public static String caminhoConfigurado() {
        String s = System.getProperty(PROPRIEDADE_JVM);
        if (preenchido(s)) return s.trim();
        s = System.getenv(VARIAVEL_AMBIENTE);
        if (preenchido(s)) return s.trim();
        s = lerCaminhoDoConfiguracaoXml();
        if (preenchido(s)) return s.trim();
        return null;
    }

    /** Todos os lugares procurados, na ordem. */
    public static List<File> candidatos() {
        List<File> lista = new ArrayList<>();
        String conf = caminhoConfigurado();
        if (conf != null) {
            lista.add(new File(conf));
            return lista; // caminho explicito: so ele vale
        }
        adicionar(lista, new File(LOCAL_ANTIGO));
        adicionar(lista, new File(LOCAL_ANTIGO_2));
        File pastaJar = pastaDoSistema();
        if (pastaJar != null) adicionar(lista, new File(pastaJar, NOME_ARQUIVO));
        adicionar(lista, new File(NOME_ARQUIVO).getAbsoluteFile());
        return lista;
    }

    /**
     * Arquivo do emitente deste cliente, ou null se nao existir nenhum.
     * Se um caminho foi configurado explicitamente, so ele vale (nao cai no local antigo,
     * para nunca emitir com a chave de outro cliente por engano).
     */
    public static File localizar() {
        for (File f : candidatos()) {
            if (f.isFile()) {
                logarUmaVez("[Emitente] Arquivo em uso: " + f.getAbsolutePath());
                return f;
            }
        }
        logarUmaVez("[Emitente] NENHUM arquivo encontrado. Procurado em:" + descricaoBusca());
        return null;
    }

    /** Texto curto para a barra de status: caminho em uso ou aviso. */
    public static String descricaoEmUso() {
        File f = localizar();
        return f == null ? "NÃO CONFIGURADO" : f.getAbsolutePath();
    }

    /** Pasta onde esta o .jar do sistema (ou a pasta das classes, no desenvolvimento). */
    public static File pastaDoSistema() {
        try {
            java.net.URL u = ArquivoEmitente.class.getProtectionDomain().getCodeSource().getLocation();
            File f = new File(u.toURI());
            return f.isFile() ? f.getParentFile() : f;
        } catch (Exception e) {
            return null;
        }
    }

    private static void adicionar(List<File> lista, File f) {
        for (File x : lista) if (x.getAbsolutePath().equalsIgnoreCase(f.getAbsolutePath())) return;
        lista.add(f);
    }

    private static void logarUmaVez(String msg) {
        if (!msg.equals(ultimoLogado)) {
            ultimoLogado = msg;
            System.out.println(msg);
        }
    }

    /** Onde a tela de configuracao grava: o arquivo existente, o caminho configurado ou C:/certificados. */
    public static File destinoGravacao() {
        File f = localizar();
        if (f != null) return f;
        String conf = caminhoConfigurado();
        if (conf != null) return new File(conf);
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        if (windows) return new File(LOCAL_ANTIGO);
        File pastaJar = pastaDoSistema();
        return pastaJar != null ? new File(pastaJar, NOME_ARQUIVO) : new File(NOME_ARQUIVO).getAbsoluteFile();
    }

    /** Texto com os lugares procurados, para mensagens de erro. */
    public static String descricaoBusca() {
        StringBuilder sb = new StringBuilder();
        for (File f : candidatos()) sb.append("\n  - ").append(f.getPath());
        return sb.toString();
    }

    /** Le o arquivo (UTF-8). Lanca IllegalStateException com instrucoes se nao existir. */
    public static Properties ler() {
        File f = localizar();
        if (f == null) {
            throw new IllegalStateException("Arquivo do emitente (" + NOME_ARQUIVO + ") nao encontrado."
                    + "\nConfigure em Cadastros > Configuracao Fiscal do Emitente."
                    + "\nLocais procurados:" + descricaoBusca());
        }
        return ler(f);
    }

    public static Properties ler(File f) {
        Properties p = new Properties();
        try (InputStreamReader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (Exception e) {
            throw new IllegalStateException("Nao foi possivel ler " + f.getPath() + ": " + e.getMessage(), e);
        }
        return p;
    }

    /** Le sem lancar erro (vazio se nao houver arquivo). */
    public static Properties lerSeExistir() {
        File f = localizar();
        if (f == null) return new Properties();
        try {
            return ler(f);
        } catch (Exception e) {
            return new Properties();
        }
    }

    /**
     * Grava os valores no arquivo deste cliente. Chaves que ja existiam no arquivo e
     * nao estao na tela sao preservadas (ex.: ENTRADA_*).
     */
    public static File gravar(Map<String, String> valores) throws Exception {
        File destino = destinoGravacao();
        Map<String, String> tudo = new LinkedHashMap<>();
        if (destino.isFile()) {
            Properties antigo = ler(destino);
            for (String k : antigo.stringPropertyNames()) tudo.put(k, antigo.getProperty(k));
        }
        tudo.putAll(valores);

        StringBuilder sb = new StringBuilder();
        sb.append("# ================================================================\n")
          .append("# EMITENTE / CHAVE DE EMISSAO DE NOTA FISCAL - arquivo DESTE CLIENTE\n")
          .append("# Gerado por: Cadastros > Configuracao Fiscal do Emitente\n")
          .append("# NAO copie este arquivo para outro cliente: cada empresa tem o seu\n")
          .append("# certificado A1, CSC e dados fiscais.\n")
          .append("# ================================================================\n");
        for (String k : CHAVES) {
            if (tudo.containsKey(k)) sb.append(k).append('=').append(escapar(tudo.remove(k))).append('\n');
        }
        if (!tudo.isEmpty()) {
            sb.append("\n# --- outras configuracoes ---\n");
            for (Map.Entry<String, String> e : tudo.entrySet()) {
                sb.append(e.getKey()).append('=').append(escapar(e.getValue())).append('\n');
            }
        }
        File pasta = destino.getAbsoluteFile().getParentFile();
        if (pasta != null && !pasta.exists()) pasta.mkdirs();
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(destino), StandardCharsets.UTF_8)) {
            w.write(sb.toString());
        }
        return destino;
    }

    // ------------------------------------------------------------------
    private static String lerCaminhoDoConfiguracaoXml() {
        File xml = new File(CONFIGURACAO_XML);
        if (!xml.isFile()) {
            File pastaJar = pastaDoSistema();
            if (pastaJar != null) xml = new File(pastaJar, CONFIGURACAO_XML);
        }
        if (!xml.isFile()) return null;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setExpandEntityReferences(false);
            Document doc = f.newDocumentBuilder().parse(xml);
            NodeList nl = doc.getElementsByTagName("emitente");
            if (nl.getLength() > 0) return nl.item(0).getTextContent();
        } catch (Exception e) {
            System.err.println("[Emitente] Nao foi possivel ler " + CONFIGURACAO_XML + ": " + e.getMessage());
        }
        return null;
    }

    /** Escapa barras invertidas e quebras de linha para o formato .properties. */
    private static String escapar(String v) {
        if (v == null) return "";
        return v.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n");
    }

    private static boolean preenchido(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
