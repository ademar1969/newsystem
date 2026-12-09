package financeiro;

import javax.swing.*;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import java.awt.*;

/**
 * Tema visual no padrao visual do sistema (cores claras, azul de destaque, grade de dados).
 * Aplicado uma vez no inicio (Main), vale para todas as telas e dialogos.
 */
public final class TemaPadrao {

    /** Barra superior (shell). */
    public static final Color SHELL = new Color(0x35, 0x4A, 0x5F);
    /** Azul de destaque (botao principal, links, aba selecionada). */
    public static final Color DESTAQUE = new Color(0x0A, 0x6E, 0xD1);
    /** Azul escuro dos titulos de grupo. */
    public static final Color AZUL_ESCURO = new Color(0x08, 0x54, 0xA0);
    /** Texto padrao. */
    public static final Color TEXTO = new Color(0x0B, 0x2A, 0x5B);
    public static final Color TEXTO_SUAVE = new Color(0x2E, 0x4F, 0x7A);
    /** Fundo da area de trabalho. */
    public static final Color FUNDO = new Color(0xEC, 0xF2, 0xF9);
    /** Fundo de cabecalhos / barras. */
    public static final Color BARRA = new Color(0xDD, 0xE9, 0xF6);
    public static final Color BORDA = new Color(0xB7, 0xCB, 0xE0);
    public static final Color LINHA_ALTERNADA = new Color(0xF1, 0xF6, 0xFC);
    public static final Color SELECAO = new Color(0xC9, 0xE0, 0xF8);
    /** Faixa de titulo das secoes (quadros) e cabecalho das grades. */
    public static final Color FAIXA = new Color(0xD4, 0xE5, 0xF7);
    /** Botoes: azul mais escuro ao passar o mouse e ao clicar. */
    public static final Color BOTAO_HOVER = new Color(0xD2, 0xE5, 0xFA);
    public static final Color BOTAO_PRESSIONADO = new Color(0xBF, 0xD9, 0xF6);
    /** Tamanho da fonte de todos os botoes. */
    public static final float FONTE_BOTAO = 15f;
    /** Tamanho da fonte de todo o programa (rotulos, campos, grades, abas, arvores...). */
    public static final float FONTE_GERAL = 14f;

    private TemaPadrao() { }

    public static void aplicar() {
        janelasNoTopo();
        try {
            UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");
        } catch (Throwable semFlatLaf) {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignorado) { }
            return;
        }
        fonteGeral(FONTE_GERAL);
        put("Panel.background", FUNDO);
        put("OptionPane.background", FUNDO);
        put("RootPane.background", FUNDO);
        put("Viewport.background", Color.WHITE);
        put("Label.foreground", TEXTO);
        // texto de todo o sistema em azul escuro forte (campos, listas, arvore, abas, menus, caixas)
        for (String k : new String[]{"TextField.foreground", "FormattedTextField.foreground", "PasswordField.foreground",
                "TextArea.foreground", "TextPane.foreground", "EditorPane.foreground", "ComboBox.foreground",
                "Spinner.foreground", "List.foreground", "Tree.foreground", "Tree.textForeground", "CheckBox.foreground",
                "RadioButton.foreground", "Menu.foreground", "MenuItem.foreground", "CheckBoxMenuItem.foreground",
                "RadioButtonMenuItem.foreground", "MenuBar.foreground", "ToolTip.foreground", "OptionPane.messageForeground",
                "TitledBorder.titleColor", "ToggleButton.foreground", "Label.disabledForeground"})
            put(k, TEXTO);
        put("Label.disabledForeground", TEXTO_SUAVE);
        put("TextField.placeholderForeground", new Color(0x5A, 0x78, 0x9E));
        put("CheckBox.background", FUNDO);
        put("RadioButton.background", FUNDO);

        // botoes: fonte 15; a cor de cada um vem da funcao (CoresBotoes: vermelho/verde/amarelo/azul)
        UIManager.put("Button.arc", 6);
        UIManager.put("Component.arc", 4);
        UIManager.put("TextComponent.arc", 4);
        Font fb = UIManager.getFont("Button.font");
        if (fb != null) UIManager.put("Button.font", new FontUIResource(fb.deriveFont(Font.BOLD, FONTE_BOTAO)));
        // padrao (o CoresBotoes repinta pela funcao): azul CLARO com texto azul escuro
        Color fundoBotao = new Color(0x1F, 0x6F, 0xC5), textoBotao = Color.WHITE;
        put("Button.background", fundoBotao);
        put("Button.foreground", textoBotao);
        put("Button.borderColor", new Color(0x18, 0x5D, 0xA8));
        put("Button.hoverBackground", new Color(0x18, 0x5D, 0xA8));
        put("Button.hoverBorderColor", textoBotao);
        put("Button.pressedBackground", new Color(0x12, 0x4C, 0x8C));
        put("Button.focusedBackground", fundoBotao);
        put("Button.focusedBorderColor", new Color(0x7F, 0xB4, 0xEA));
        put("Button.disabledBackground", new Color(0xEE, 0xF1, 0xF4));
        put("Button.disabledBorderColor", BORDA);
        put("Button.disabledText", new Color(0x8A, 0x96, 0xA2));
        put("Button.default.background", fundoBotao);
        put("Button.default.foreground", textoBotao);
        put("Button.default.borderColor", textoBotao);
        put("Button.default.hoverBackground", new Color(0x18, 0x5D, 0xA8));
        put("Button.default.hoverBorderColor", textoBotao);
        put("Button.default.pressedBackground", new Color(0x12, 0x4C, 0x8C));
        put("Button.default.focusedBackground", fundoBotao);
        // menus com a mesma fonte dos botoes (nao fica discrepante)
        for (String k : new String[]{"MenuBar.font", "Menu.font", "MenuItem.font", "CheckBoxMenuItem.font",
                "RadioButtonMenuItem.font", "PopupMenu.font"}) {
            Font fm = UIManager.getFont(k);
            if (fm != null) UIManager.put(k, new FontUIResource(fm.deriveFont(FONTE_BOTAO)));
        }
        // botoes dentro de barras (JToolBar): o FlatLaf so pinta o fundo no hover; Ui.estiloBotaoBarra pinta sempre
        put("Button.toolbar.hoverBackground", BOTAO_HOVER);
        put("Button.toolbar.pressedBackground", BOTAO_PRESSIONADO);
        put("Component.focusColor", new Color(0x7F, 0xB4, 0xEA));
        put("Component.borderColor", new Color(0xB8, 0xC1, 0xC9));
        UIManager.put("Component.focusWidth", 1);

        // grade
        put("Table.background", Color.WHITE);
        put("Table.foreground", TEXTO);
        put("Table.alternateRowColor", LINHA_ALTERNADA);
        put("Table.selectionBackground", SELECAO);
        put("Table.selectionForeground", TEXTO);
        put("Table.selectionInactiveBackground", new Color(0xE4, 0xEE, 0xF8));
        put("Table.selectionInactiveForeground", TEXTO);
        put("Table.gridColor", new Color(0xE1, 0xE5, 0xE9));
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", true);
        UIManager.put("Table.intercellSpacing", new Dimension(1, 1));
        put("TableHeader.background", FAIXA);
        put("TableHeader.foreground", AZUL_ESCURO);
        put("TableHeader.hoverBackground", SELECAO);
        put("TableHeader.separatorColor", BORDA);
        put("TableHeader.bottomSeparatorColor", BORDA);
        UIManager.put("TableHeader.height", 26);

        // abas (todas as JTabbedPane do sistema): faixa azul clara, aba escolhida azul mais forte com sublinhado
        // azul e texto azul escuro. As abas de tela da janela principal ganham a cor do grupo (TelaPrincipal).
        put("TabbedPane.background", BARRA);
        put("TabbedPane.foreground", new Color(0x0A, 0x4F, 0x96));
        put("TabbedPane.selectedBackground", new Color(0xB9, 0xD6, 0xF5));
        put("TabbedPane.selectedForeground", AZUL_ESCURO);
        put("TabbedPane.focusColor", new Color(0xB9, 0xD6, 0xF5));
        put("TabbedPane.underlineColor", DESTAQUE);
        put("TabbedPane.inactiveUnderlineColor", DESTAQUE);
        put("TabbedPane.hoverColor", new Color(0xCB, 0xDF, 0xF5));
        put("TabbedPane.contentAreaColor", BORDA);
        put("TabbedPane.closeForeground", new Color(0x4A, 0x6A, 0x8C));
        put("TabbedPane.closeHoverBackground", new Color(0xF5, 0xC0, 0xC0));
        put("TabbedPane.closeHoverForeground", new Color(0xA1, 0x1B, 0x1B));
        UIManager.put("TabbedPane.tabHeight", 32);
        UIManager.put("TabbedPane.tabSelectionHeight", 4);
        UIManager.put("TabbedPane.showTabSeparators", true);
        put("TabbedPane.tabSeparatorColor", BORDA);

        // arvores e listas: selecao azul clara (texto continua escuro)
        put("Tree.background", new Color(0xF7, 0xFA, 0xFE));
        put("Tree.selectionBackground", SELECAO);
        put("Tree.selectionForeground", TEXTO);
        put("Tree.selectionInactiveBackground", new Color(0xDD, 0xEA, 0xF8));
        put("Tree.selectionInactiveForeground", TEXTO);
        put("List.selectionBackground", SELECAO);
        put("List.selectionForeground", TEXTO);
        put("List.selectionInactiveBackground", new Color(0xDD, 0xEA, 0xF8));
        put("List.selectionInactiveForeground", TEXTO);

        put("MenuBar.background", new Color(0xF4, 0xF8, 0xFD));
        put("ToolBar.background", BARRA);
        put("TitledBorder.titleColor", AZUL_ESCURO);
        put("ScrollPane.background", FUNDO);
        put("SplitPane.background", FUNDO);
        put("ToolTip.background", new Color(0xFF, 0xFF, 0xE8));

        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        ToolTipManager.sharedInstance().setDismissDelay(20_000);
        // cor de cada botao pela funcao (excluir vermelho, salvar verde, consultar amarelo, demais azul)
        CoresBotoes.instalar();
    }

    /** Todas as fontes padrao do tema (*.font) no tamanho informado, mantendo estilo (negrito etc.). */
    private static void fonteGeral(float tamanho) {
        UIDefaults d = UIManager.getLookAndFeelDefaults();
        Font base = d.getFont("defaultFont");
        if (base != null) UIManager.put("defaultFont", new FontUIResource(base.deriveFont(tamanho)));
        for (Object k : new java.util.ArrayList<>(d.keySet())) {
            if (!(k instanceof String) || !((String) k).endsWith(".font")) continue;
            Font f = d.getFont(k);
            if (f != null && f.getSize2D() < tamanho) UIManager.put(k, new FontUIResource(f.deriveFont(tamanho)));
        }
    }

    private static boolean topoInstalado;

    /**
     * Todo popup / janela filha (dialogos, mensagens, janelas de fotos...) abre encostado no TOPO da tela,
     * e se for mais alto que a tela, encolhe para caber: assim os botoes de baixo nunca ficam cortados.
     * A janela principal e a de login nao mudam.
     */
    private static void janelasNoTopo() {
        if (topoInstalado) return;
        topoInstalado = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(ev -> {
            if (ev.getID() != java.awt.event.WindowEvent.WINDOW_OPENED) return;
            Window w = ((java.awt.event.WindowEvent) ev).getWindow();
            if (w instanceof TelaPrincipal) return;
            if (!(w instanceof Dialog) && !(w instanceof Frame)) return;   // menus e dicas (JWindow) ficam onde estao
            colocarNoTopo(w);
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    /** Encosta a janela no topo da area util do monitor dela (sem a barra de tarefas) e limita ao tamanho da tela. */
    public static void colocarNoTopo(Window w) {
        GraphicsConfiguration gc = w.getGraphicsConfiguration();
        if (gc == null) return;
        Rectangle tela = gc.getBounds();
        Insets bordas = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        Rectangle util = new Rectangle(tela.x + bordas.left, tela.y + bordas.top,
                tela.width - bordas.left - bordas.right, tela.height - bordas.top - bordas.bottom);
        int largura = Math.min(w.getWidth(), util.width);
        int altura = Math.min(w.getHeight(), util.height);
        int x = Math.max(util.x, Math.min(w.getX(), util.x + util.width - largura));
        if (largura != w.getWidth() || altura != w.getHeight()) w.setSize(largura, altura);
        w.setLocation(x, util.y);
    }

    // ---------------------------------------------------------------------
    // Cor de cada GRUPO de telas (a mesma dos cartoes do Menu do usuario):
    // usada nas abas de tela, na arvore "Telas do sistema" e no titulo de cada tela.
    // ---------------------------------------------------------------------
    public static final Color GRUPO_VENDAS = new Color(0x0A, 0x6E, 0xD1);
    public static final Color GRUPO_CADASTROS = new Color(0x0B, 0x7A, 0x8A);
    public static final Color GRUPO_NFE = new Color(0x10, 0x7E, 0x3E);
    public static final Color GRUPO_ESTOQUE = new Color(0xE9, 0x73, 0x0C);
    public static final Color GRUPO_FINANCEIRO = new Color(0x5B, 0x4D, 0xB1);
    public static final Color GRUPO_GERENCIAL = new Color(0x1F, 0x4E, 0x79);
    public static final Color GRUPO_SISTEMA = new Color(0x6A, 0x6D, 0x70);
    public static final Color GRUPO_FAVORITOS = new Color(0xB5, 0x8A, 0x00);
    public static final Color GRUPO_UTILITARIOS = new Color(0x8D, 0x5A, 0x2B);
    public static final Color GRUPO_AGENTES = new Color(0x00, 0x83, 0x8F);

    private static final java.util.Map<String, String> PASTA_DO_CODIGO = new java.util.concurrent.ConcurrentHashMap<>();

    /** A janela principal informa a pasta (grupo) de cada codigo de tela. */
    public static void registrarPasta(String codigo, String pasta) {
        if (codigo != null && pasta != null) PASTA_DO_CODIGO.put(codigo, pasta);
    }

    /** Cor do grupo (pasta do menu): Vendas, Cadastros, NF-e, Estoque, Financeiro, Relatorios, Sistema. */
    public static Color corDaPasta(String pasta) {
        String p = pasta == null ? "" : java.text.Normalizer.normalize(pasta, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase();
        if (p.startsWith("favorit")) return GRUPO_FAVORITOS;
        if (p.startsWith("venda")) return GRUPO_VENDAS;
        if (p.startsWith("cadastro")) return GRUPO_CADASTROS;
        if (p.startsWith("nf")) return GRUPO_NFE;
        if (p.startsWith("estoque")) return GRUPO_ESTOQUE;
        if (p.startsWith("financ")) return GRUPO_FINANCEIRO;
        if (p.startsWith("relat") || p.startsWith("gerenc")) return GRUPO_GERENCIAL;
        if (p.startsWith("sistema")) return GRUPO_SISTEMA;
        if (p.startsWith("utilit")) return GRUPO_UTILITARIOS;
        if (p.startsWith("agente")) return GRUPO_AGENTES;
        return DESTAQUE;
    }

    /** Cor do grupo de uma tela pelo codigo (PV01, NF01...); tela sem grupo = azul padrao. */
    public static Color corDoCodigo(String codigo) {
        if (codigo == null || codigo.isEmpty()) return DESTAQUE;
        String pasta = PASTA_DO_CODIGO.get(codigo);
        if (pasta != null) return corDaPasta(pasta);
        String pre = codigo.length() >= 2 ? codigo.substring(0, 2).toUpperCase() : codigo;
        switch (pre) {
            case "PV": case "OR": case "DC": case "PW": return GRUPO_VENDAS;
            case "CL": case "PR": case "FN": case "BC": case "US": case "EM": return GRUPO_CADASTROS;
            case "NF": case "SF": return GRUPO_NFE;
            case "NE": case "DV": return GRUPO_ESTOQUE;
            case "FI": case "CR": case "CT": return GRUPO_FINANCEIRO;
            case "RL": case "MT": return GRUPO_GERENCIAL;
            case "SI": return GRUPO_SISTEMA;
            case "AG": return GRUPO_AGENTES;
            default: return DESTAQUE;
        }
    }

    /** Mistura a cor com o branco: fracao 0 = branco, 1 = a propria cor (fundos claros do grupo). */
    public static Color clara(Color c, double fracao) {
        return misturar(c, Color.WHITE, fracao);
    }

    /** Versao escura da cor (texto legivel sobre fundo claro). */
    public static Color escura(Color c) {
        return misturar(c, Color.BLACK, 0.62);
    }

    public static Color misturar(Color a, Color b, double fracaoA) {
        double f = Math.max(0, Math.min(1, fracaoA));
        return new Color((int) Math.round(a.getRed() * f + b.getRed() * (1 - f)),
                (int) Math.round(a.getGreen() * f + b.getGreen() * (1 - f)),
                (int) Math.round(a.getBlue() * f + b.getBlue() * (1 - f)));
    }

    public static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static void put(String chave, Color c) {
        UIManager.put(chave, new ColorUIResource(c));
    }
}
