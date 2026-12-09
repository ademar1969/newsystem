package termica;

import termica.conexao.Conexao;
import termica.conexao.Conexoes;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Impressao DIRETA na termica (ESC/POS), sem passar pelo desenho do Windows.
 * Epson, Elgin (i9), Bematech, Tanca e demais compativeis ESC/POS.
 * Meio de envio configurado em {@link TelaConfiguracaoTermica}: USB direto, rede (9100),
 * serial/COM ou fila do Windows em modo RAW (os bytes vao crus, o driver nao desenha nada).
 *
 * Uso pelas telas:
 *   ImpressoraTermica.imprimirLinhas(this, linhas, "Pedido 123");   // texto ja formatado em colunas
 *   ImpressoraTermica.enviar(bytesEscPos);                           // comandos prontos (ex.: DANFE NFC-e)
 */
public final class ImpressoraTermica {

    private ImpressoraTermica() { }

    /** true se a termica foi configurada nesta instalacao e esta marcada para uso. */
    public static boolean configurada() {
        try {
            return ConfigTermica.existe() && ConfigTermica.carregar().ativa;
        } catch (Throwable t) {
            return false;
        }
    }

    public static ConfigTermica config() { return ConfigTermica.carregar(); }

    /** Envia bytes ESC/POS prontos pela conexao configurada. */
    public static void enviar(byte[] dados) throws Exception {
        enviar(ConfigTermica.carregar(), dados);
    }

    public static void enviar(ConfigTermica c, byte[] dados) throws Exception {
        try (Conexao con = Conexoes.criar(c)) {
            con.abrir();
            con.enviar(dados);
        } catch (NoClassDefFoundError e) {
            throw new IllegalStateException(bibliotecaFaltando(c, e), e);
        } catch (UnsatisfiedLinkError e) {
            throw new IllegalStateException("Biblioteca nativa do modo " + c.modo + " não carregou neste computador: "
                    + e.getMessage(), e);
        }
    }

    /**
     * Monta o documento a partir de linhas de texto (acentos pela code page configurada),
     * quebrando as linhas maiores que a largura da bobina, e corta o papel no final.
     */
    public static byte[] montar(ConfigTermica c, List<String> linhas) {
        EscPos p = new EscPos(c.charset);
        p.inicializar().codePage(c.codePage).fonteB(c.fonteB);
        int col = Math.max(16, c.colunas);
        for (String l : linhas) {
            for (String parte : quebrar(l == null ? "" : l.replace("\t", "    ").replace("\r", ""), col)) p.linha(parte);
        }
        p.avancar(4).cortar(c.corte);
        return p.bytes();
    }

    /**
     * Imprime as linhas na termica, mostrando erro/aviso na tela.
     * Se a termica ainda nao foi configurada, oferece abrir a configuracao.
     * @return true se enviou.
     */
    public static boolean imprimirLinhas(Component pai, List<String> linhas, String titulo) {
        if (!configurada()) {
            int op = JOptionPane.showConfirmDialog(pai, "A impressora térmica ainda não foi configurada neste computador.\n"
                    + "Configurar agora?", "Impressão térmica", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return false;
            TelaConfiguracaoTermica.abrir(pai);
            if (!configurada()) return false;
        }
        ConfigTermica c = ConfigTermica.carregar();
        Cursor antes = pai == null ? null : pai.getCursor();
        try {
            if (pai != null) pai.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            enviar(c, montar(c, linhas));
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(pai, "Não foi possível imprimir " + (titulo == null ? "" : "\"" + titulo + "\" ")
                            + "na térmica.\n\n" + e.getMessage() + "\n\nImpressora: " + c,
                    "Impressão térmica", JOptionPane.ERROR_MESSAGE);
            return false;
        } finally {
            if (pai != null) pai.setCursor(antes);
        }
    }

    /** Mesmo que {@link #imprimirLinhas} a partir de um texto com quebras de linha. */
    public static boolean imprimirTexto(Component pai, String texto, String titulo) {
        List<String> l = new ArrayList<>();
        for (String s : (texto == null ? "" : texto).split("\n", -1)) l.add(s);
        while (!l.isEmpty() && l.get(l.size() - 1).trim().isEmpty()) l.remove(l.size() - 1);
        return imprimirLinhas(pai, l, titulo);
    }

    /** Abre a gaveta de dinheiro ligada a impressora. */
    public static void abrirGaveta() throws Exception {
        enviar(CupomTeste.gaveta());
    }

    // ------------------------------------------------------------------ auxiliares

    static List<String> quebrar(String s, int col) {
        List<String> r = new ArrayList<>();
        if (s.length() <= col) { r.add(s); return r; }
        String resto = s;
        while (resto.length() > col) {
            int corte = resto.lastIndexOf(' ', col);
            if (corte < col / 2) corte = col;
            r.add(resto.substring(0, corte));
            resto = resto.substring(corte).replaceFirst("^ ", "");
        }
        if (!resto.isEmpty()) r.add(resto);
        return r;
    }

    private static String bibliotecaFaltando(ConfigTermica c, Throwable e) {
        String lib = "USB".equals(c.modo) ? "usb4java" : "SERIAL".equals(c.modo) ? "jSerialComm" : "zxing";
        return "A biblioteca " + lib + " não está no sistema (" + e.getMessage() + ").\n"
                + "Gere o sistema de novo com o pom.xml atualizado (mvn package).";
    }
}
