package visao;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Lê o arquivo "fiscal.properties" (na raiz da aplicação, junto do configuracao.xml).
 * Se o arquivo não existir, ele é criado com um modelo comentado.
 * Toda configuração de NFC-e / NF-e / impressão fica nesse arquivo: não é preciso recompilar.
 */
public class ConfiguracaoFiscal {

    public static final String ARQUIVO = "fiscal.properties";
    private static Properties props;

    public static synchronized String get(String chave, String padrao) {
        if (props == null) carregar();
        String v = props.getProperty(chave);
        return (v == null || v.trim().isEmpty()) ? padrao : v.trim();
    }

    public static synchronized void recarregar() {
        props = null;
    }

    /**
     * fiscal.properties: o que estiver AO LADO DO JAR; se não houver, o da pasta de onde o sistema foi aberto
     * (como era antes); se não existir nenhum, cria ao lado do jar. Antes era só a pasta de onde foi aberto:
     * abrindo por um atalho com outra pasta em "Iniciar em", o sistema não achava a configuração.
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

    private static void carregar() {
        props = new Properties();
        File f = arquivo();
        if (!f.exists()) criarModelo(f);
        try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            props.load(r);
        } catch (Exception e) {
            System.err.println("Não foi possível ler " + ARQUIVO + ": " + e.getMessage());
        }
    }

    private static void criarModelo(File f) {
        String modelo =
                "# ================================================================\n" +
                "# CONFIGURAÇÃO FISCAL DO PDV\n" +
                "# Use {ID_VENDA} onde o número do pedido deve ser informado.\n" +
                "# Nos caminhos de pastas use / (ex.: C:/Fiscal) em vez de barra invertida\n" +
                "# ================================================================\n" +
                "\n" +
                "# --- Empresa: os dados vem da tabela 'empresa' do banco ---\n" +
                "# Informe o id da empresa/filial deste caixa (vazio = primeira cadastrada)\n" +
                "empresa.id=\n" +
                "\n" +
                "# --- Valor aproximado dos tributos (Lei 12.741/2012), em % ---\n" +
                "tributos.percentual_aproximado=0\n" +
                "tributos.fonte=IBPT\n" +
                "\n" +
                "# --- NFC-e: escolha UMA das opcoes ---\n" +
                "# 1) Programa externo (exemplo):\n" +
                "#    nfce.comando=java -jar C:/Fiscal/Emissor.jar NFCE {ID_VENDA}\n" +
                "# 2) Stored procedure no MySQL (recebe o id da venda):\n" +
                "#    nfce.procedure=sp_emitir_nfce\n" +
                "nfce.comando=\n" +
                "nfce.procedure=\n" +
                "\n" +
                "# --- NF-e: mesmas opcoes ---\n" +
                "nfe.comando=\n" +
                "nfe.procedure=\n" +
                "\n" +
                "# --- Impressao do pedido ---\n" +
                "# largura em caracteres (48 = impressora termica 80mm, 32 = 58mm)\n" +
                "impressao.colunas=48\n" +
                "impressao.fonte_tamanho=8\n";
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(modelo);
        } catch (Exception e) {
            System.err.println("Não foi possível criar " + ARQUIVO + ": " + e.getMessage());
        }
    }
}
