package integracao;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Configuracao do Modulo Integracao entre Filiais.
 * Arquivo: integracao.properties na pasta do sistema (a mesma do configuracao.xml).
 * Se nao existir, e criado com os valores padrao na primeira abertura.
 */
public final class ConfigIntegracao {

    public static final String ARQUIVO = "integracao.properties";

    /** Codigo desta filial no integrador (1, 2...). */
    public static int FILIAL = 1;
    public static String FILIAL_NOME = "";

    // Integrador na nuvem Aplica Digital (HTTPS + MariaDB). Cada cliente e identificado pelo CNPJ
    // e cada loja pela sua chave (gerada no aplicativo de consulta, menu Filiais).
    /** Endereco do servidor (so muda em teste; vazio = nuvem Aplica Digital). */
    public static String NUVEM_URL = "";
    public static final String NUVEM_PADRAO = "https://164.152.253.184:8091";
    public static String CNPJ_CLIENTE = "";
    public static String CHAVE_FILIAL = "";

    /** Como o mesmo produto e reconhecido nas filiais: CODIGO (codigo_produto), EAN ou CONTROLE. */
    public static String CHAVE_PRODUTO = "CODIGO";
    /** Codigo da loja na tabela produtos (vazio = todos os produtos do banco local). */
    public static String LOJA = "";
    /** Coluna de estoque principal da tabela produtos. */
    public static String COLUNA_ESTOQUE = "saldo_estoque";
    /** Segunda coluna de estoque atualizada junto (o PDV atualiza as duas). Vazio = nenhuma. */
    public static String COLUNA_ESTOQUE_2 = "estoque";
    public static boolean PERMITIR_ESTOQUE_NEGATIVO = false;
    /** Quantos dias para tras o faturamento e reenviado a cada sincronizacao. */
    public static int DIAS_FATURAMENTO = 60;
    /** Sincronizacao automatica enquanto o modulo estiver aberto (0 = desligada). */
    public static int SINCRONIZAR_AUTO_MINUTOS = 0;

    private static boolean carregado = false;
    /** true quando o integracao.properties nao existia (primeira abertura nesta maquina). */
    public static boolean ARQUIVO_NOVO = false;

    private ConfigIntegracao() { }

    public static synchronized void carregar() {
        if (carregado) return;
        recarregar();
    }

    /**
     * integracao.properties: o que estiver AO LADO DO JAR; se não houver, o da pasta de onde o sistema foi aberto
     * (como era antes); se não existir nenhum, fica ao lado do jar.
     */
    public static File arquivo() {
        File pasta = null;
        try { pasta = util.Conexao.pastaDoSistema(); } catch (Throwable ignorado) { }
        File doJar = pasta == null ? null : new File(pasta, ARQUIVO);
        if (doJar != null && doJar.isFile()) return doJar;
        File daPastaAberta = new File(ARQUIVO).getAbsoluteFile();
        if (daPastaAberta.isFile()) return daPastaAberta;
        return doJar != null ? doJar : daPastaAberta;
    }

    public static synchronized void recarregar() {
        File f = arquivo();
        if (!f.exists()) {
            ARQUIVO_NOVO = true;
            try { salvar(); } catch (Exception e) { System.err.println("[Integracao] Nao foi possivel criar " + ARQUIVO + ": " + e.getMessage()); }
            carregado = true;
            return;
        }
        Properties p = new Properties();
        try (InputStreamReader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (Exception e) {
            System.err.println("[Integracao] Erro lendo " + ARQUIVO + ": " + e.getMessage());
        }
        FILIAL = inteiro(p, "FILIAL", FILIAL);
        FILIAL_NOME = p.getProperty("FILIAL_NOME", FILIAL_NOME).trim();
        NUVEM_URL = p.getProperty("NUVEM_URL", NUVEM_URL).trim();
        CNPJ_CLIENTE = p.getProperty("CNPJ_CLIENTE", CNPJ_CLIENTE).replaceAll("\\D", "");
        CHAVE_FILIAL = p.getProperty("CHAVE_FILIAL", CHAVE_FILIAL).trim();
        CHAVE_PRODUTO = p.getProperty("CHAVE_PRODUTO", CHAVE_PRODUTO).trim().toUpperCase();
        if (!CHAVE_PRODUTO.matches("CODIGO|EAN|CONTROLE")) CHAVE_PRODUTO = "CODIGO";
        LOJA = p.getProperty("LOJA", LOJA).trim();
        COLUNA_ESTOQUE = coluna(p.getProperty("COLUNA_ESTOQUE", COLUNA_ESTOQUE), "saldo_estoque");
        COLUNA_ESTOQUE_2 = coluna(p.getProperty("COLUNA_ESTOQUE_2", COLUNA_ESTOQUE_2), "");
        PERMITIR_ESTOQUE_NEGATIVO = "true".equalsIgnoreCase(p.getProperty("PERMITIR_ESTOQUE_NEGATIVO", "false").trim())
                || "sim".equalsIgnoreCase(p.getProperty("PERMITIR_ESTOQUE_NEGATIVO", "").trim());
        DIAS_FATURAMENTO = Math.max(1, inteiro(p, "DIAS_FATURAMENTO", DIAS_FATURAMENTO));
        SINCRONIZAR_AUTO_MINUTOS = Math.max(0, inteiro(p, "SINCRONIZAR_AUTO_MINUTOS", SINCRONIZAR_AUTO_MINUTOS));
        carregado = true;
    }

    public static synchronized void salvar() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("# ============================================================\n")
          .append("# MODULO INTEGRACAO ENTRE FILIAIS\n")
          .append("# Cada filial tem o seu arquivo. Troque FILIAL para 2 na outra loja.\n")
          .append("# ============================================================\n")
          .append("FILIAL=").append(FILIAL).append('\n')
          .append("FILIAL_NOME=").append(FILIAL_NOME).append('\n')
          .append("\n# Integrador na nuvem Aplica Digital (HTTPS)\n")
          .append("# CNPJ do cliente e chave desta loja: gerada no aplicativo de consulta, menu Filiais\n")
          .append("CNPJ_CLIENTE=").append(CNPJ_CLIENTE).append('\n')
          .append("CHAVE_FILIAL=").append(CHAVE_FILIAL).append('\n')
          .append(NUVEM_URL.isEmpty() ? "" : "NUVEM_URL=" + NUVEM_URL + "\n")
          .append("\n# Como o mesmo produto e reconhecido nas filiais: CODIGO | EAN | CONTROLE\n")
          .append("CHAVE_PRODUTO=").append(CHAVE_PRODUTO).append('\n')
          .append("# Codigo da loja na tabela produtos (vazio = todos)\n")
          .append("LOJA=").append(LOJA).append('\n')
          .append("COLUNA_ESTOQUE=").append(COLUNA_ESTOQUE).append('\n')
          .append("COLUNA_ESTOQUE_2=").append(COLUNA_ESTOQUE_2).append('\n')
          .append("PERMITIR_ESTOQUE_NEGATIVO=").append(PERMITIR_ESTOQUE_NEGATIVO).append('\n')
          .append("\n# Faturamento: dias reenviados a cada sincronizacao\n")
          .append("DIAS_FATURAMENTO=").append(DIAS_FATURAMENTO).append('\n')
          .append("# Sincronizacao automatica com o modulo aberto (minutos, 0 = desligada)\n")
          .append("SINCRONIZAR_AUTO_MINUTOS=").append(SINCRONIZAR_AUTO_MINUTOS).append('\n');
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(arquivo()), StandardCharsets.UTF_8)) {
            w.write(sb.toString());
        }
    }

    public static String urlNuvem() {
        String u = NUVEM_URL.isEmpty() ? NUVEM_PADRAO : NUVEM_URL;
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    /** Texto para as telas (sem mostrar endereco). */
    public static String descricaoServidor() {
        String c = CNPJ_CLIENTE.length() == 14 ? CNPJ_CLIENTE.substring(0, 2) + "." + CNPJ_CLIENTE.substring(2, 5) + "."
                + CNPJ_CLIENTE.substring(5, 8) + "/" + CNPJ_CLIENTE.substring(8, 12) + "-" + CNPJ_CLIENTE.substring(12) : "(CNPJ nao informado)";
        return "nuvem Aplica Digital - cliente " + c;
    }

    public static String descricaoFilial() {
        return FILIAL + (FILIAL_NOME.isEmpty() ? "" : " - " + FILIAL_NOME);
    }

    private static int inteiro(Properties p, String k, int padrao) {
        try { return Integer.parseInt(p.getProperty(k, String.valueOf(padrao)).trim()); } catch (Exception e) { return padrao; }
    }

    private static String coluna(String v, String padrao) {
        String t = v == null ? "" : v.trim();
        if (t.isEmpty()) return padrao;
        return t.matches("[A-Za-z_][A-Za-z0-9_]*") ? t : padrao;
    }
}
