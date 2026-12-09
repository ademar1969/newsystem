package financeiro;

import javax.swing.*;
import javax.swing.plaf.basic.BasicArrowButton;
import java.awt.*;
import java.text.Normalizer;

/**
 * Cor dos botoes pela FUNCAO, em todo o sistema (instalado uma vez no TemaPadrao):
 *   vermelho .. excluir, remover, apagar, estornar, inutilizar, cancelar (nota, orcamento...)
 *   verde ..... salvar, gravar, confirmar, finalizar, concluir, registrar
 *   amarelo ... consultas: executar, consultar, buscar, pesquisar, procurar, atualizar, localizar, filtrar, escolher
 *               e os atalhos de periodo (Hoje, Mes anterior...)
 *   azul ...... todos os outros
 * Cada botao e pintado quando entra numa tela (inclusive nas barras) e de novo se o texto mudar.
 * Uma tela pode forcar a cor com b.putClientProperty(CHAVE, PERIGO / GRAVAR / CONSULTA / NORMAL),
 * ou deixar o botao como esta com b.putClientProperty(CHAVE, SEM_COR).
 */
public final class CoresBotoes {

    public static final String CHAVE = "vn.cor";
    public static final String NORMAL = "normal", PERIGO = "perigo", GRAVAR = "gravar", CONSULTA = "consulta", SEM_COR = "sem";

    private static final String[] P_PERIGO = {"excluir", "remover", "apagar", "estornar", "inutilizar", "descartar"};
    private static final String[] P_GRAVAR = {"salvar", "gravar", "confirmar", "finalizar", "concluir", "registrar"};
    private static final String[] P_CONSULTA = {"executar", "consultar", "buscar", "pesquisar", "procurar", "atualizar",
            "localizar", "filtrar", "escolher"};

    /** {fundo, hover, pressionado, texto, borda} de cada cor: tons FORTES com texto branco (amarelo com texto escuro). */
    private static final String[][] PALETA = {
            {"#1F6FC5", "#185DA8", "#124C8C", "#FFFFFF", "#185DA8"},   // normal (azul)
            {"#C62828", "#A82020", "#8C1919", "#FFFFFF", "#A82020"},   // perigo (vermelho)
            {"#2E7D32", "#256A29", "#1D5720", "#FFFFFF", "#256A29"},   // gravar (verde)
            {"#F2B705", "#DDA600", "#C49300", "#2B2000", "#C49300"},   // consulta (amarelo, texto escuro)
    };

    private static boolean instalado;

    private CoresBotoes() { }

    /** Pinta todo JButton que for colocado em qualquer tela daqui para frente. */
    public static synchronized void instalar() {
        if (instalado) return;
        instalado = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(ev -> {
            if (ev.getID() != java.awt.event.ContainerEvent.COMPONENT_ADDED) return;
            Component filho = ((java.awt.event.ContainerEvent) ev).getChild();
            if (filho instanceof JButton) colorir((JButton) filho);
        }, AWTEvent.CONTAINER_EVENT_MASK);
    }

    /** Aplica a cor da funcao do botao (pode chamar de novo: so repinta se precisar). */
    public static void colorir(JButton b) {
        if (!deveColorir(b)) return;
        if (b.getClientProperty("vn.corOuvinte") == null) {
            b.putClientProperty("vn.corOuvinte", Boolean.TRUE);
            b.addPropertyChangeListener("text", e -> colorir(b));
            b.addPropertyChangeListener("icon", e -> colorir(b));
        }
        String[] p = PALETA[indice(b)];
        Color fundo = Color.decode(p[0]), texto = Color.decode(p[3]);
        String estilo = "background:" + p[0] + ";foreground:" + p[3] + ";borderColor:" + p[4]
                + ";hoverBackground:" + p[1] + ";hoverBorderColor:" + p[3] + ";pressedBackground:" + p[2]
                + ";focusedBackground:" + p[0] + ";toolbar.hoverBackground:" + p[1] + ";toolbar.pressedBackground:" + p[2]
                + ";disabledBackground:#DDE3E8;disabledBorderColor:#C8CED3;disabledText:#7A8794";
        if (!estilo.equals(b.getClientProperty("FlatLaf.style"))) b.putClientProperty("FlatLaf.style", estilo);
        if (!fundo.equals(b.getBackground())) b.setBackground(fundo);     // cor explicita: a barra (JToolBar) tambem pinta
        if (!texto.equals(b.getForeground())) b.setForeground(texto);
        if (b.getFont() != null && !b.getFont().isBold()) b.setFont(b.getFont().deriveFont(Font.BOLD));
        Icon i = b.getIcon();
        if (Icones.nosso(i) && !texto.equals(Icones.corMono(i))) b.setIcon(Icones.mono(i, texto));
    }

    private static boolean deveColorir(JButton b) {
        if (b instanceof BasicArrowButton) return false;                       // setas de combo, spinner, rolagem
        if (SEM_COR.equals(b.getClientProperty(CHAVE))) return false;
        if (!b.isContentAreaFilled()) return false;                            // botoes-link (menu, Dema)
        String t = b.getText();
        return (t != null && !t.trim().isEmpty()) || Icones.nosso(b.getIcon());
    }

    private static int indice(JButton b) {
        Object forcada = b.getClientProperty(CHAVE);
        if (PERIGO.equals(forcada)) return 1;
        if (GRAVAR.equals(forcada)) return 2;
        if (CONSULTA.equals(forcada)) return 3;
        if (NORMAL.equals(forcada)) return 0;
        String t = normalizar(b.getText());
        if (t.isEmpty()) return 0;
        if (contem(t, P_PERIGO) || (t.startsWith("cancelar ") && t.length() > 9)) return 1;   // "Cancelar" sozinho = desistir
        if (contem(t, P_GRAVAR)) return 2;
        if (contem(t, P_CONSULTA)) return 3;
        return 0;
    }

    private static boolean contem(String t, String[] palavras) {
        for (String p : palavras) if (t.startsWith(p) || t.contains(" " + p)) return true;
        return false;
    }

    /** Sem HTML, sem acento, minusculo. */
    private static String normalizar(String s) {
        if (s == null) return "";
        s = s.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ");
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return s.toLowerCase().replaceAll("\\s+", " ").trim();
    }
}
