package entrada;

import java.io.FileInputStream;
import java.util.Properties;

/**
 * Configuracoes do modulo de entrada. Le o mesmo emitente.properties da NFC-e,
 * mas nada aqui e obrigatorio: se o arquivo nao existir, usa os padroes.
 */
public final class ConfigEntrada {

    /** Arquivo do emitente deste cliente (local definido por fiscal.ArquivoEmitente). */
    public static String ARQUIVO = fiscal.ArquivoEmitente.NOME_ARQUIVO;

    /** CNPJ da loja (usado para avisar se a nota nao foi emitida para esta loja). */
    public static String CNPJ_LOJA = "";
    /** Codigo da loja na tabela produtos (vazio = todas). */
    public static String LOJA = "";
    /** Coluna de estoque que recebe a entrada. Sua tabela tem "saldo_estoque" e "estoque". */
    public static String COLUNA_ESTOQUE = "saldo_estoque";
    /** Similaridade minima para ligar automatico (0 a 1). Abaixo disso so sugere. */
    public static double SIMILARIDADE_AUTOMATICA = 0.85;
    /** Similaridade minima para sugerir um produto. */
    public static double SIMILARIDADE_MINIMA = 0.45;
    /** Margem (%) usada no preco de venda dos produtos cadastrados pela nota. */
    public static double MARGEM_PADRAO_NOVOS = 30.0;

    private ConfigEntrada() { }

    public static void carregar() {
        java.io.File arquivo = fiscal.ArquivoEmitente.localizar();
        if (arquivo == null) return; // tudo opcional
        ARQUIVO = arquivo.getPath();
        Properties p;
        try {
            p = fiscal.ArquivoEmitente.ler(arquivo);
        } catch (Exception e) {
            return; // tudo opcional
        }
        CNPJ_LOJA = p.getProperty("CNPJ_EMITENTE", "").replaceAll("[^0-9]", "");
        LOJA = p.getProperty("LOJA", "").trim();
        COLUNA_ESTOQUE = p.getProperty("ENTRADA_COLUNA_ESTOQUE", COLUNA_ESTOQUE).trim();
        if (!COLUNA_ESTOQUE.matches("[A-Za-z_]+")) COLUNA_ESTOQUE = "saldo_estoque";
        SIMILARIDADE_AUTOMATICA = numero(p, "ENTRADA_SIMILARIDADE_AUTO", SIMILARIDADE_AUTOMATICA);
        SIMILARIDADE_MINIMA = numero(p, "ENTRADA_SIMILARIDADE_MIN", SIMILARIDADE_MINIMA);
        MARGEM_PADRAO_NOVOS = numero(p, "ENTRADA_MARGEM_NOVOS", MARGEM_PADRAO_NOVOS);
    }

    private static double numero(Properties p, String chave, double padrao) {
        try {
            return Double.parseDouble(p.getProperty(chave, String.valueOf(padrao)).replace(",", ".").trim());
        } catch (Exception e) {
            return padrao;
        }
    }
}
