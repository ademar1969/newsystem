package ajuda;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.*;
import java.awt.geom.*;

/**
 * O Dema: assistente do NewSystem, desenhado no proprio codigo (sem imagem).
 * Cabelo e barba grisalhos, oculos de armacao fina e camiseta vermelha.
 *
 * Desenho num espaco de 200 x 240 unidades, escalado para o tamanho do componente.
 * Para trocar por uma ilustracao profissional, basta mudar paintComponent para desenhar a imagem.
 */
public class Dema extends JComponent {

    public enum Humor { NORMAL, DICA, ATENCAO, FELIZ }

    // ---- cores (tiradas da foto)
    static final Color PELE = new Color(0xE9, 0xB8, 0x98);
    static final Color PELE_SOMBRA = new Color(0xD3, 0x98, 0x76);
    static final Color PELE_CLARA = new Color(0xF3, 0xCD, 0xB2);
    static final Color CABELO = new Color(0xDD, 0xDD, 0xD8);
    static final Color CABELO_SOMBRA = new Color(0xA8, 0xA8, 0xA2);
    static final Color CABELO_LUZ = new Color(0xF4, 0xF4, 0xF1);
    static final Color BARBA = new Color(0xD6, 0xD5, 0xD0);
    static final Color BARBA_SOMBRA = new Color(0xAE, 0xAC, 0xA6);
    static final Color SOBRANCELHA = new Color(0x6E, 0x66, 0x60);
    static final Color IRIS = new Color(0x5E, 0x3C, 0x24);
    static final Color OCULOS = new Color(0x7F, 0x80, 0x84);
    static final Color CAMISA = new Color(0xB8, 0x26, 0x2D);
    static final Color CAMISA_SOMBRA = new Color(0x93, 0x1C, 0x22);
    static final Color CAMISA_LUZ = new Color(0xCC, 0x3A, 0x40);
    static final Color CONTORNO = new Color(0x5A, 0x3E, 0x33);
    static final Color BOCA = new Color(0x7A, 0x2E, 0x2A);

    private Humor humor = Humor.NORMAL;
    private float boca;          // 0 = fechada ... 1 = bem aberta
    private boolean piscando;
    private boolean falando;
    private int quadro;
    private final Timer animacao;

    public Dema() {
        setOpaque(false);
        setPreferredSize(new Dimension(170, 204));
        animacao = new Timer(95, e -> passo());
        animacao.start();
    }

    public void setHumor(Humor h) { humor = h == null ? Humor.NORMAL : h; repaint(); }

    public Humor getHumor() { return humor; }

    /** Liga/desliga o movimento da boca. */
    public void setFalando(boolean f) {
        falando = f;
        if (!f) boca = 0;
        repaint();
    }

    public void parar() { animacao.stop(); }

    private void passo() {
        quadro++;
        boolean antes = piscando;
        int ciclo = quadro % 46;                       // pisca a cada ~4,4 s
        piscando = ciclo == 0 || ciclo == 1;
        float b = boca;
        if (falando) {
            double t = quadro * 0.9;
            b = (float) Math.max(0, 0.55 * Math.sin(t) + 0.35 * Math.sin(t * 2.3 + 1) + 0.25);
            if (b > 1) b = 1;
        }
        if (b != boca || antes != piscando) {
            boca = b;
            repaint();
        }
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        desenhar(g, getWidth(), getHeight(), humor, boca, piscando);
        g.dispose();
    }

    // =====================================================================
    // DESENHO
    // =====================================================================
    public static void desenhar(Graphics2D g, int w, int h, Humor humor, float boca, boolean piscando) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double esc = Math.min(w / 200.0, h / 252.0);     // 12 unidades de folga para o topete
        g.translate((w - 200 * esc) / 2, h - 240 * esc);
        g.scale(esc, esc);

        corpo(g);
        orelhas(g);
        rosto(g);
        cabelo(g);
        barba(g, humor, boca);
        olhos(g, humor, piscando);
        sobrancelhas(g, humor);
        nariz(g);
        oculos(g);
        if (humor == Humor.DICA) maoDedo(g);
        if (humor == Humor.FELIZ) maoPolegar(g);
    }

    private static void contorno(Graphics2D g, Shape s, Color fundo, float espessura) {
        g.setColor(fundo);
        g.fill(s);
        g.setColor(CONTORNO);
        g.setStroke(new BasicStroke(espessura, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(s);
    }

    private static void corpo(Graphics2D g) {
        // pescoco
        Path2D pesc = new Path2D.Double();
        pesc.moveTo(78, 150);
        pesc.lineTo(122, 150);
        pesc.lineTo(126, 190);
        pesc.lineTo(74, 190);
        pesc.closePath();
        contorno(g, pesc, PELE_SOMBRA, 2f);

        // camiseta
        Path2D cam = new Path2D.Double();
        cam.moveTo(8, 240);
        cam.curveTo(8, 205, 22, 186, 58, 178);
        cam.curveTo(70, 176, 76, 174, 80, 172);
        cam.curveTo(88, 192, 112, 192, 120, 172);
        cam.curveTo(124, 174, 130, 176, 142, 178);
        cam.curveTo(178, 186, 192, 205, 192, 240);
        cam.closePath();
        contorno(g, cam, CAMISA, 2.4f);

        // sombras e dobras
        g.setColor(CAMISA_SOMBRA);
        g.fill(new Ellipse2D.Double(150, 200, 40, 60));
        g.fill(new Ellipse2D.Double(10, 205, 30, 50));
        g.setColor(CAMISA_LUZ);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new QuadCurve2D.Double(46, 205, 52, 222, 50, 238));
        g.draw(new QuadCurve2D.Double(154, 205, 148, 222, 150, 238));

        // gola em V
        Path2D gola = new Path2D.Double();
        gola.moveTo(79, 172);
        gola.curveTo(86, 196, 114, 196, 121, 172);
        g.setColor(CAMISA_SOMBRA);
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(gola);
        g.setColor(CONTORNO);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(gola);
        g.setColor(CAMISA);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new QuadCurve2D.Double(36, 240, 34, 222, 42, 206));
        g.draw(new QuadCurve2D.Double(164, 240, 166, 222, 158, 206));
    }

    private static void orelhas(Graphics2D g) {
        for (int lado = -1; lado <= 1; lado += 2) {
            double cx = 100 + lado * 58;
            Shape o = new Ellipse2D.Double(cx - 11, 78, 22, 32);
            contorno(g, o, PELE, 2f);
            g.setColor(PELE_SOMBRA);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(cx - 6, 84, 12, 20, lado < 0 ? 100 : -80, 170, Arc2D.OPEN));
        }
    }

    private static Shape formaRosto() {
        Path2D r = new Path2D.Double();
        r.moveTo(100, 22);
        r.curveTo(136, 22, 160, 44, 160, 84);
        r.curveTo(160, 128, 140, 162, 100, 166);
        r.curveTo(60, 162, 40, 128, 40, 84);
        r.curveTo(40, 44, 64, 22, 100, 22);
        r.closePath();
        return r;
    }

    private static void rosto(Graphics2D g) {
        Shape r = formaRosto();
        contorno(g, r, PELE, 2.4f);
        // bochechas rosadas
        Shape clip = g.getClip();
        g.clip(r);
        g.setColor(new Color(0xE8, 0x9E, 0x8A, 120));
        g.fill(new Ellipse2D.Double(52, 100, 26, 16));
        g.fill(new Ellipse2D.Double(122, 100, 26, 16));
        g.setColor(PELE_CLARA);
        g.fill(new Ellipse2D.Double(78, 44, 44, 18));
        g.setClip(clip);
    }

    private static void cabelo(Graphics2D g) {
        // laterais curtas (acima das orelhas)
        for (int lado = -1; lado <= 1; lado += 2) {
            Path2D l = new Path2D.Double();
            double x = 100 + lado * 60;
            l.moveTo(x, 84);
            l.curveTo(x, 64, 100 + lado * 56, 46, 100 + lado * 46, 36);
            l.lineTo(100 + lado * 44, 54);
            l.curveTo(100 + lado * 50, 60, 100 + lado * 52, 72, 100 + lado * 53, 86);
            l.closePath();
            contorno(g, l, new Color(0xC4, 0xC4, 0xBF), 1.8f);
        }
        // topete: volume para cima, penteado para tras e um pouco para o lado
        Path2D t = new Path2D.Double();
        t.moveTo(42, 70);
        t.curveTo(36, 40, 48, 18, 70, 10);
        t.curveTo(82, -4, 112, -8, 132, 2);
        t.curveTo(156, 12, 166, 34, 160, 66);
        t.curveTo(154, 52, 146, 44, 136, 40);
        t.curveTo(128, 46, 112, 46, 96, 42);
        t.curveTo(80, 46, 62, 50, 52, 46);
        t.curveTo(46, 54, 44, 62, 42, 70);
        t.closePath();
        contorno(g, t, CABELO, 2.2f);

        // mechas
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(CABELO_SOMBRA);
        g.draw(new CubicCurve2D.Double(60, 42, 70, 22, 92, 12, 120, 10));
        g.draw(new CubicCurve2D.Double(76, 42, 86, 24, 108, 16, 136, 16));
        g.draw(new CubicCurve2D.Double(98, 40, 108, 26, 128, 22, 148, 28));
        g.draw(new CubicCurve2D.Double(52, 54, 52, 38, 62, 24, 80, 16));
        g.setColor(CABELO_LUZ);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new CubicCurve2D.Double(70, 22, 84, 6, 104, 0, 124, 2));
        g.setColor(CABELO_SOMBRA);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new CubicCurve2D.Double(66, 34, 74, 14, 96, 2, 118, 0));
    }

    private static void barba(Graphics2D g, Humor humor, float boca) {
        // barba cheia e curta: costeletas, bochechas baixas e queixo
        Path2D b = new Path2D.Double();
        b.moveTo(41, 86);
        b.curveTo(43, 108, 50, 118, 58, 122);
        b.curveTo(68, 118, 78, 121, 86, 127);
        b.curveTo(94, 123, 106, 123, 114, 127);
        b.curveTo(122, 121, 132, 118, 142, 122);
        b.curveTo(150, 118, 157, 108, 159, 86);
        b.curveTo(162, 124, 146, 170, 100, 174);
        b.curveTo(54, 170, 38, 124, 41, 86);
        b.closePath();
        contorno(g, b, BARBA, 2.2f);

        // textura
        Shape clip = g.getClip();
        g.clip(b);
        g.setColor(BARBA_SOMBRA);
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 70; i++) {
            double x = 42 + r.nextDouble() * 116, y = 118 + r.nextDouble() * 56;
            g.draw(new Line2D.Double(x, y, x + (r.nextDouble() - 0.5) * 3, y + 3 + r.nextDouble() * 2));
        }
        g.setColor(new Color(0xFF, 0xFF, 0xFF, 90));
        g.fill(new Ellipse2D.Double(84, 150, 32, 14));
        g.setClip(clip);

        // boca (dentro da barba)
        double abre = 2 + boca * 13;
        if (humor == Humor.FELIZ && boca < 0.2f) abre = 9;
        Shape bocaForma;
        if (humor == Humor.ATENCAO && boca < 0.2f) {
            bocaForma = new Ellipse2D.Double(94, 138, 12, 9);
        } else {
            Path2D m = new Path2D.Double();
            double larg = humor == Humor.FELIZ ? 21 : 16;
            double curva = humor == Humor.FELIZ ? 4 : 2;
            m.moveTo(100 - larg, 137 - curva);
            m.curveTo(100 - larg / 2, 140, 100 + larg / 2, 140, 100 + larg, 137 - curva);
            m.curveTo(100 + larg * 0.6, 139 + abre, 100 - larg * 0.6, 139 + abre, 100 - larg, 137 - curva);
            m.closePath();
            bocaForma = m;
        }
        g.setColor(BOCA);
        g.fill(bocaForma);
        if (abre > 6) {   // dentes e lingua
            Shape c2 = g.getClip();
            g.clip(bocaForma);
            g.setColor(Color.WHITE);
            g.fill(new Rectangle2D.Double(78, 133, 44, 6));
            g.setColor(new Color(0xD9, 0x6A, 0x6A));
            g.fill(new Ellipse2D.Double(90, 139 + abre * 0.55, 20, 12));
            g.setClip(c2);
        }
        g.setColor(CONTORNO);
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(bocaForma);

        // bigode
        Path2D bg = new Path2D.Double();
        bg.moveTo(76, 137);
        bg.curveTo(79, 124, 92, 121, 100, 126);
        bg.curveTo(108, 121, 121, 124, 124, 137);
        bg.curveTo(117, 131, 108, 131, 100, 133);
        bg.curveTo(92, 131, 83, 131, 76, 137);
        bg.closePath();
        contorno(g, bg, BARBA, 1.8f);
        g.setColor(BARBA_SOMBRA);
        g.setStroke(new BasicStroke(1f));
        for (int i = 0; i < 6; i++) {
            g.draw(new Line2D.Double(84 + i * 2.5, 127, 82 + i * 2.5, 132));
            g.draw(new Line2D.Double(104 + i * 2.5, 127, 106 + i * 2.5, 132));
        }
        // cavanhaque sob a boca
        g.setColor(BARBA_SOMBRA);
        g.fill(new Ellipse2D.Double(94, 145 + abre * 0.8, 12, 7));
    }

    private static void olhos(Graphics2D g, Humor humor, boolean piscando) {
        double y = 86;
        for (int lado = -1; lado <= 1; lado += 2) {
            double cx = 100 + lado * 22;
            if (piscando || humor == Humor.FELIZ) {
                g.setColor(CONTORNO);
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (humor == Humor.FELIZ && !piscando) {
                    g.draw(new Arc2D.Double(cx - 9, y - 4, 18, 14, 20, 140, Arc2D.OPEN));   // olhos sorrindo
                } else {
                    g.draw(new QuadCurve2D.Double(cx - 9, y + 1, cx, y + 5, cx + 9, y + 1));
                }
                continue;
            }
            double alt = humor == Humor.ATENCAO ? 15 : 12;
            Shape branco = new Ellipse2D.Double(cx - 10, y - alt / 2, 20, alt);
            contorno(g, branco, Color.WHITE, 1.6f);
            g.setColor(IRIS);
            g.fill(new Ellipse2D.Double(cx - 5.5, y - 5.5, 11, 11));
            g.setColor(new Color(0x24, 0x18, 0x10));
            g.fill(new Ellipse2D.Double(cx - 2.6, y - 2.6, 5.2, 5.2));
            g.setColor(Color.WHITE);
            g.fill(new Ellipse2D.Double(cx + 0.5, y - 4, 3, 3));
            // palpebra superior
            g.setColor(PELE_SOMBRA);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(cx - 11, y - alt / 2 - 2, 22, alt + 2, 20, 140, Arc2D.OPEN));
        }
    }

    private static void sobrancelhas(Graphics2D g, Humor humor) {
        double sobe = humor == Humor.ATENCAO ? -6 : humor == Humor.FELIZ ? -3 : humor == Humor.DICA ? -2 : 0;
        g.setColor(SOBRANCELHA);
        for (int lado = -1; lado <= 1; lado += 2) {
            double cx = 100 + lado * 22;
            Path2D s = new Path2D.Double();
            double inc = humor == Humor.DICA && lado > 0 ? -3 : 0;     // uma levantada na dica
            s.moveTo(cx - lado * 13, 72 + sobe + 2);
            s.curveTo(cx - lado * 6, 66 + sobe, cx + lado * 6, 65 + sobe + inc, cx + lado * 14, 70 + sobe + inc);
            s.curveTo(cx + lado * 6, 69 + sobe + inc, cx - lado * 6, 70 + sobe, cx - lado * 13, 75 + sobe + 2);
            s.closePath();
            g.fill(s);
        }
    }

    private static void nariz(Graphics2D g) {
        // sombra lateral e ponta arredondada
        g.setColor(PELE_SOMBRA);
        Path2D lado = new Path2D.Double();
        lado.moveTo(104, 92);
        lado.curveTo(106, 102, 112, 106, 112, 112);
        lado.curveTo(112, 117, 106, 119, 103, 117);
        lado.curveTo(106, 112, 104, 102, 101, 92);
        lado.closePath();
        g.fill(lado);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(CONTORNO);
        g.draw(new CubicCurve2D.Double(88, 108, 86, 116, 93, 120, 97, 117));
        g.draw(new CubicCurve2D.Double(112, 108, 114, 116, 107, 120, 103, 117));
        g.draw(new QuadCurve2D.Double(96, 117, 100, 119, 104, 117));
        g.setColor(PELE_CLARA);
        g.fill(new Ellipse2D.Double(96, 98, 6, 13));
    }

    private static void oculos(Graphics2D g) {
        // meio aro (fio de nylon embaixo), armacao fina e retangular
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int lado = -1; lado <= 1; lado += 2) {
            double cx = 100 + lado * 23;
            RoundRectangle2D lente = new RoundRectangle2D.Double(cx - 18, 75, 36, 24, 10, 12);
            g.setColor(new Color(0xCF, 0xE4, 0xF2, 70));
            g.fill(lente);
            g.setColor(new Color(0xFF, 0xFF, 0xFF, 120));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(cx - 12 + lado * 2, 80, cx - 6 + lado * 2, 78));
            g.setColor(OCULOS);
            g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(cx - 18, 75, 36, 24, 0, 180, Arc2D.OPEN));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(lente);
            // haste ate a orelha
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(cx + lado * 18, 82, 100 + lado * 56, 86));
        }
        // ponte
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new QuadCurve2D.Double(95, 82, 100, 78, 105, 82));
    }

    /** Mao com o indicador levantado ("uma dica"). */
    private static void maoDedo(Graphics2D g) {
        AffineTransform t = g.getTransform();
        g.translate(158, 166);
        g.rotate(Math.toRadians(-8));
        // manga
        contorno(g, new RoundRectangle2D.Double(-16, 40, 34, 40, 10, 10), CAMISA, 2f);
        // punho
        contorno(g, new RoundRectangle2D.Double(-14, 4, 30, 38, 14, 14), PELE, 2f);
        // dedo indicador
        contorno(g, new RoundRectangle2D.Double(-4, -30, 11, 40, 10, 10), PELE, 2f);
        g.setColor(PELE_SOMBRA);
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(-12, 18, 14, 18));
        g.draw(new Line2D.Double(-12, 28, 14, 28));
        g.setTransform(t);
    }

    /** Mao com o polegar para cima ("deu certo"). */
    private static void maoPolegar(Graphics2D g) {
        AffineTransform t = g.getTransform();
        g.translate(156, 170);
        contorno(g, new RoundRectangle2D.Double(-16, 38, 34, 40, 10, 10), CAMISA, 2f);
        contorno(g, new RoundRectangle2D.Double(-16, 2, 34, 38, 14, 14), PELE, 2f);
        contorno(g, new RoundRectangle2D.Double(-15, -24, 15, 32, 13, 13), PELE, 2f);
        g.setColor(PELE_SOMBRA);
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 3; i++) g.draw(new Line2D.Double(0, 12 + i * 9, 16, 12 + i * 9));
        g.setTransform(t);
    }
}
