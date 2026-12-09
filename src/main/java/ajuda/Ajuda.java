package ajuda;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Ajuda do sistema apresentada pelo Dema.
 *
 * Os textos ficam em /ajuda/ajuda.txt (dentro do jar). Para corrigir ou completar sem gerar
 * o jar de novo, coloque um ajuda.txt na pasta do NewSystemV1.jar: os topicos dele substituem
 * os do jar que tiverem o mesmo codigo.
 *
 * Formato do arquivo:
 *   # comentario
 *   == PR01 | Produtos              (codigo da tela | titulo)
 *   == PV01, PV02 | Pre-venda       (varios codigos com o mesmo texto)
 *   {dica} texto da primeira fala   ({normal} {dica} {atencao} {feliz} = expressao do Dema)
 *   - item de lista
 *   --                               (proxima fala)
 *   texto da segunda fala com *negrito*
 *
 * Telas (abas): o codigo da tela (PR01, NF01...). Janelas de dialogo: o nome da classe
 * (DialogoBaixa, DialogoCertificado...). Login: LOGIN. Aba Menu: MENU. Apresentacao: BEMVINDO.
 */
public final class Ajuda {

    /** Propriedade colocada na moldura de cada aba com o codigo da tela. */
    public static final String PROPRIEDADE = "vn.ajuda";

    public static final class Fala {
        public final Dema.Humor humor;
        public final String html;
        public final String texto;

        Fala(Dema.Humor humor, String html, String texto) {
            this.humor = humor;
            this.html = html;
            this.texto = texto;
        }
    }

    public static final class Topico {
        public final String titulo;
        public final List<Fala> falas;

        Topico(String titulo, List<Fala> falas) {
            this.titulo = titulo;
            this.falas = falas;
        }
    }

    private static final Preferences PREF = Preferences.userNodeForPackage(Ajuda.class);
    private static Map<String, Topico> topicos;

    /**
     * Treinamento oferecido pelo Dema quando a ajuda nao resolveu ("Ainda com dúvida?" na ultima fala).
     * A tela principal liga (so quando o agendamento de treinamento esta configurado).
     */
    public interface OfertaTreinamento {
        /** Abre a agenda do treinamento. modulo = titulo da ajuda; codigo = tela (PV01, NF01...). */
        void abrir(Window dono, String modulo, String codigo, String duvida);

        /** Valor da hora para o texto do Dema ("R$ 50,00"). */
        String valorHora();
    }

    private static volatile OfertaTreinamento oferta;

    public static void setOfertaTreinamento(OfertaTreinamento o) { oferta = o; }

    static OfertaTreinamento ofertaTreinamento() { return oferta; }

    /** Telas em que o Dema nao oferece treinamento (antes do login e as proprias janelas do treinamento). */
    static boolean ofereceTreinamento(String chave) {
        if (oferta == null) return false;
        String k = chave == null ? "" : chave.trim().toUpperCase(Locale.ROOT);
        return !(k.equals("LOGIN") || k.equals("SI09") || k.equals("DIALOGOAGENDATREINAMENTO") || k.equals("DIALOGOPIXTREINAMENTO")
                || k.equals("DIALOGOCONEXAO") || k.equals("TELALOGIN"));
    }

    private Ajuda() { }

    // =====================================================================
    // API usada pelas telas
    // =====================================================================

    /** Mostra o Dema explicando a tela. titulo e usado se o topico nao existir. */
    public static void mostrar(Component origem, String chave, String titulo) {
        Topico t = topico(chave);
        if (t == null) t = porTitulo(titulo);
        if (t == null) {
            Topico p = topico("PADRAO");
            List<Fala> falas = p != null ? p.falas : Collections.singletonList(
                    new Fala(Dema.Humor.NORMAL, "Ainda não tenho explicação para esta tela.", "Ainda não tenho explicação para esta tela."));
            t = new Topico(titulo == null || titulo.isEmpty() ? chave : titulo, falas);
        }
        JanelaDema.mostrar(janelaDe(origem), t, chave);
    }

    /** Apresentacao do Dema; com soPrimeiraVez = true, so aparece uma vez por usuario do Windows. */
    public static void apresentar(Component origem, boolean soPrimeiraVez) {
        if (soPrimeiraVez && PREF.getBoolean("apresentado", false)) return;
        PREF.putBoolean("apresentado", true);
        mostrar(origem, "BEMVINDO", "Olá! Eu sou o Dema");
    }

    /** Botao redondo "?" que chama o Dema para a tela informada. */
    public static JButton botao(String chave, String titulo) {
        JButton b = new JButton(new IconeAjuda(18));
        b.setToolTipText("Ajuda desta tela com o Dema (F1)");
        b.setFocusable(false);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> mostrar(b, chave, titulo));
        return b;
    }

    /**
     * Coloca o "?" e o F1 no rodape padrao das janelas de dialogo (Ui.rodapeDialogo).
     * O topico e o nome da classe da janela. Quando o rodape esta dentro de uma aba,
     * o "?" fica escondido: a moldura da aba ja tem o seu.
     */
    public static void instalarRodape(JPanel rodape) {
        JButton b = new JButton(new IconeAjuda(20));
        b.setToolTipText("Ajuda desta janela com o Dema (F1)");
        b.setFocusable(false);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Runnable acao = () -> {
            Window w = SwingUtilities.getWindowAncestor(rodape);
            String chave = chaveDe(rodape);
            String titulo = w instanceof Dialog ? ((Dialog) w).getTitle() : w instanceof Frame ? ((Frame) w).getTitle() : "";
            mostrar(rodape, chave, titulo);
        };
        b.addActionListener(e -> acao.run());
        JPanel esq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        esq.setOpaque(false);
        esq.add(b);
        rodape.add(esq, BorderLayout.WEST);
        rodape.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) == 0
                    && (e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0) return;
            boolean naAba = dentroDeAba(rodape);
            esq.setVisible(!naAba);
            KeyStroke f1 = KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0);
            if (naAba) rodape.unregisterKeyboardAction(f1);
            else rodape.registerKeyboardAction(ev -> {
                // a janela ja usa o F1 para outra coisa (ex.: "F1 - Usar credito" na troca)? Ela tem prioridade.
                JRootPane rp = SwingUtilities.getRootPane(rodape);
                Object k = rp == null ? null : rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(f1);
                Action propria = k == null ? null : rp.getActionMap().get(k);
                if (propria != null && propria.isEnabled()) {
                    propria.actionPerformed(new java.awt.event.ActionEvent(rp, java.awt.event.ActionEvent.ACTION_PERFORMED, "F1"));
                } else {
                    acao.run();
                }
            }, f1, JComponent.WHEN_IN_FOCUSED_WINDOW);
        });
    }

    /** Codigo da aba que contem o componente, ou o nome da classe da janela. */
    public static String chaveDe(Component c) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p instanceof JComponent) {
                Object v = ((JComponent) p).getClientProperty(PROPRIEDADE);
                if (v != null) return v.toString();
            }
        }
        Window w = SwingUtilities.getWindowAncestor(c);
        return w == null ? "PADRAO" : w.getClass().getSimpleName();
    }

    private static boolean dentroDeAba(Component c) {
        for (Component p = c.getParent(); p != null; p = p.getParent()) {
            if (p instanceof JComponent && ((JComponent) p).getClientProperty(PROPRIEDADE) != null) return true;
        }
        return false;
    }

    private static Window janelaDe(Component c) {
        if (c == null) return null;
        return c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
    }

    // =====================================================================
    // TOPICOS
    // =====================================================================

    public static synchronized Topico topico(String chave) {
        if (topicos == null) carregar();
        return chave == null ? null : topicos.get(chave.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Janelas sem classe propria (JDialog simples): topicos "== @Comeco do titulo | ..."
     * valem para as janelas cujo titulo comeca com esse texto.
     */
    static synchronized Topico porTitulo(String titulo) {
        if (titulo == null || titulo.trim().isEmpty()) return null;
        if (topicos == null) carregar();
        String t = titulo.trim().toUpperCase(Locale.ROOT);
        String melhor = null;
        for (String k : topicos.keySet()) {
            if (k.startsWith("@") && t.startsWith(k.substring(1)) && (melhor == null || k.length() > melhor.length())) melhor = k;
        }
        return melhor == null ? null : topicos.get(melhor);
    }

    /** Todos os codigos com texto (para conferencia). */
    public static synchronized Set<String> chaves() {
        if (topicos == null) carregar();
        return new TreeSet<>(topicos.keySet());
    }

    /** Rele os textos (usado depois de editar o ajuda.txt externo). */
    public static synchronized void recarregar() { topicos = null; }

    private static void carregar() {
        topicos = new HashMap<>();
        try (InputStream in = Ajuda.class.getResourceAsStream("/ajuda/ajuda.txt")) {
            if (in != null) ler(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.err.println("[Ajuda] " + e);
        }
        File externo = arquivoExterno();
        if (externo != null && externo.isFile()) {
            try (Reader r = new InputStreamReader(new FileInputStream(externo), StandardCharsets.UTF_8)) {
                ler(r);
                System.out.println("[Ajuda] textos complementares: " + externo.getAbsolutePath());
            } catch (IOException e) {
                System.err.println("[Ajuda] " + externo + ": " + e);
            }
        }
    }

    private static File arquivoExterno() {
        try {
            // pasta do NewSystemV1.jar (funciona também dentro do jar do Spring Boot)
            File pasta = util.Conexao.pastaDoSistema();
            return pasta == null ? null : new File(pasta, "ajuda.txt");
        } catch (Exception e) {
            return null;
        }
    }

    static void ler(Reader r) throws IOException {
        BufferedReader br = new BufferedReader(r);
        List<String> chaves = null;
        String titulo = null;
        List<List<String>> paginas = new ArrayList<>();
        List<String> atual = new ArrayList<>();
        String linha;
        while ((linha = br.readLine()) != null) {
            if (linha.startsWith("﻿")) linha = linha.substring(1);
            String t = linha.trim();
            if (t.startsWith("#")) continue;
            if (t.startsWith("==")) {
                guardar(chaves, titulo, paginas, atual);
                String cab = t.substring(2).trim();
                int barra = cab.indexOf('|');
                titulo = barra >= 0 ? cab.substring(barra + 1).trim() : "";
                chaves = new ArrayList<>();
                for (String c : (barra >= 0 ? cab.substring(0, barra) : cab).split(",")) {
                    if (!c.trim().isEmpty()) chaves.add(c.trim().toUpperCase(Locale.ROOT));
                }
                paginas = new ArrayList<>();
                atual = new ArrayList<>();
            } else if (t.equals("--")) {
                paginas.add(atual);
                atual = new ArrayList<>();
            } else if (chaves != null) {
                // {dica}, {atencao}... no meio de uma fala comeca a proxima fala (com a nova expressao)
                if (t.startsWith("{") && t.indexOf('}') > 0 && atual.stream().anyMatch(x -> !x.isEmpty())) {
                    paginas.add(atual);
                    atual = new ArrayList<>();
                }
                atual.add(t);
            }
        }
        guardar(chaves, titulo, paginas, atual);
    }

    private static void guardar(List<String> chaves, String titulo, List<List<String>> paginas, List<String> atual) {
        if (chaves == null || chaves.isEmpty()) return;
        List<List<String>> todas = new ArrayList<>(paginas);
        todas.add(atual);
        List<Fala> falas = new ArrayList<>();
        for (List<String> p : todas) {
            Fala f = fala(p);
            if (f != null) falas.add(f);
        }
        if (falas.isEmpty()) return;
        Topico tp = new Topico(titulo, falas);
        for (String c : chaves) topicos.put(c, tp);
    }

    /** Monta uma fala: paragrafos, listas com "-" e *negrito*. */
    private static Fala fala(List<String> linhas) {
        while (!linhas.isEmpty() && linhas.get(0).isEmpty()) linhas.remove(0);
        while (!linhas.isEmpty() && linhas.get(linhas.size() - 1).isEmpty()) linhas.remove(linhas.size() - 1);
        if (linhas.isEmpty()) return null;
        Dema.Humor humor = Dema.Humor.NORMAL;
        String primeira = linhas.get(0);
        if (primeira.startsWith("{")) {
            int f = primeira.indexOf('}');
            if (f > 0) {
                String h = primeira.substring(1, f).trim().toLowerCase(Locale.ROOT);
                if (h.equals("dica")) humor = Dema.Humor.DICA;
                else if (h.equals("atencao") || h.equals("atenção")) humor = Dema.Humor.ATENCAO;
                else if (h.equals("feliz")) humor = Dema.Humor.FELIZ;
                linhas.set(0, primeira.substring(f + 1).trim());
            }
        }
        StringBuilder html = new StringBuilder();
        StringBuilder texto = new StringBuilder();
        boolean emLista = false;
        boolean paragrafo = false;
        for (String l : linhas) {
            if (l.isEmpty()) {
                if (emLista) { html.append("</ul>"); emLista = false; }
                paragrafo = true;
                continue;
            }
            if (l.startsWith("- ")) {
                if (!emLista) { html.append("<ul>"); emLista = true; }
                html.append("<li>").append(formatar(l.substring(2))).append("</li>");
                texto.append(l.substring(2)).append(". ");
                paragrafo = false;
                continue;
            }
            if (emLista) { html.append("</ul>"); emLista = false; }
            else if (paragrafo && html.length() > 0) html.append("<br><br>");
            else if (html.length() > 0) html.append(' ');
            html.append(formatar(l));
            texto.append(l).append(' ');
            paragrafo = false;
        }
        if (emLista) html.append("</ul>");
        return new Fala(humor, html.toString(), texto.toString().replace("*", "").trim());
    }

    private static String formatar(String s) {
        String e = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return e.replaceAll("\\*([^*]+)\\*", "<b>$1</b>");
    }

    // =====================================================================
    // ICONE "?"
    // =====================================================================
    public static final class IconeAjuda implements Icon {
        private final int tam;

        public IconeAjuda(int tam) { this.tam = tam; }

        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean sobre = c instanceof AbstractButton && ((AbstractButton) c).getModel().isRollover();
            g.setColor(sobre ? new Color(0x0A, 0x5C, 0xB8) : new Color(0x0A, 0x6E, 0xD1));
            g.fillOval(x, y, tam - 1, tam - 1);
            g.setColor(Color.WHITE);
            g.setFont(new Font("Dialog", Font.BOLD, Math.round(tam * 0.72f)));
            FontMetrics fm = g.getFontMetrics();
            String q = "?";
            g.drawString(q, x + (tam - fm.stringWidth(q)) / 2f, y + (tam - fm.getHeight()) / 2f + fm.getAscent());
            g.dispose();
        }

        @Override public int getIconWidth() { return tam; }

        @Override public int getIconHeight() { return tam; }
    }
}
