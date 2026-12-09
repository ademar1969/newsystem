package etiqueta;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Gera e envia as etiquetas:
 *  - produto: DESCRICAO / Cod e Ctrl / Local / codigo de barras CODE 128;
 *  - texto livre (qualquer texto, codigo de barras opcional);
 *  - testes: moldura (medida) e regua (distancia entre etiquetas / alinhamento).
 * Formatos: ESC/POS (termica de cupom), ZPL (impressora de etiquetas) e driver do Windows (grafico).
 * Corte (nao cortar / no fim / em cada etiqueta) e etiquetas por linha (colunas no rolo) valem para todos
 * os formatos de tamanho fixo; o corte tambem vale para a termica de cupom.
 */
public final class ImpressoraEtiqueta {

    private ImpressoraEtiqueta() { }

    /** Dados de uma etiqueta e quantas copias imprimir. */
    public static class Dados {
        public String descricao = "";
        public long codigo;
        public int controle;
        public String localizacao = "";
        public int copias = 1;
        /** Texto livre (linhas separadas por \n). Diferente de null = etiqueta de texto livre. */
        public String texto;
        /** Codigo de barras opcional da etiqueta de texto livre (CODE 128). */
        public String barras;
        /** Teste de medida: borda no tamanho configurado e o tamanho escrito. */
        public boolean moldura;
        /** Teste de distancia: regua em mm nas bordas e o numero da etiqueta. */
        public boolean regua;
        /** Numero da etiqueta no teste de distancia (1, 2, 3...). */
        public int numero;
        /** Controle do produto (para o historico); 0 = texto livre ou teste. */
        public int controleProduto() { return texto != null || moldura || regua ? 0 : controle; }

        public Dados() { }

        public Dados(String descricao, long codigo, int controle, String localizacao, int copias) {
            this.descricao = descricao == null ? "" : descricao;
            this.codigo = codigo;
            this.controle = controle;
            this.localizacao = localizacao == null ? "" : localizacao;
            this.copias = copias;
        }

        public static Dados textoLivre(String texto, String barras, int copias) {
            Dados d = new Dados();
            d.texto = texto == null ? "" : texto;
            d.barras = barras == null ? "" : barras.trim();
            d.copias = copias;
            return d;
        }

        public static Dados moldura() {
            Dados d = new Dados();
            d.moldura = true;
            return d;
        }

        public static Dados regua(int numero) {
            Dados d = new Dados();
            d.regua = true;
            d.numero = numero;
            return d;
        }

        boolean teste() { return moldura || regua; }

        Dados umaCopia() {
            Dados d = new Dados(descricao, codigo, controle, localizacao, 1);
            d.texto = texto; d.barras = barras; d.moldura = moldura; d.regua = regua; d.numero = numero;
            return d;
        }
    }

    /** Envia todas as etiquetas para a impressora configurada. Retorna o total impresso. */
    public static int imprimir(ConfigEtiqueta cfg, List<Dados> lista) throws Exception {
        if (cfg.grafico()) return ImpressaoGraficaEtiqueta.imprimir(cfg, lista);
        byte[] b = gerar(cfg, lista);
        if (b.length == 0) return 0;
        termica.ImpressoraTermica.enviar(cfg.conexaoTermica(), b);
        int total = 0;
        for (Dados d : lista) total += Math.max(0, d.copias);
        return total;
    }

    public static byte[] gerar(ConfigEtiqueta cfg, List<Dados> lista) throws Exception {
        return cfg.zpl() ? zpl(cfg, lista) : escPos(cfg, lista);
    }

    /**
     * Teste de distancia: 3 linhas de etiquetas com regua (preenchendo todas as colunas), para conferir se cada
     * etiqueta comeca no lugar certo e acertar a distancia entre etiquetas, as margens e as colunas.
     */
    public static List<Dados> testeDistancia(ConfigEtiqueta cfg) {
        List<Dados> l = new ArrayList<>();
        int n = 3 * cfg.colunas();
        for (int i = 1; i <= n; i++) l.add(Dados.regua(i));
        return l;
    }

    /** Teste de medida: uma linha inteira de molduras (todas as colunas). */
    public static List<Dados> testeMedida(ConfigEtiqueta cfg) {
        List<Dados> l = new ArrayList<>();
        for (int i = 0; i < cfg.colunas(); i++) l.add(Dados.moldura());
        return l;
    }

    /** Calibracao automatica do sensor (so ZPL): a impressora puxa etiquetas e mede o tamanho e o espaco. */
    public static void calibrarZpl(ConfigEtiqueta cfg) throws Exception {
        String cmd = "^XA" + zplMidia(cfg) + "^JUS^XZ\n~JC\n";
        termica.ImpressoraTermica.enviar(cfg.conexaoTermica(), cmd.getBytes(StandardCharsets.US_ASCII));
    }

    // =====================================================================
    // Colunas: cada copia vira uma etiqueta; as etiquetas sao agrupadas em linhas
    // =====================================================================
    static List<Dados> expandir(List<Dados> lista) {
        List<Dados> l = new ArrayList<>();
        for (Dados d : lista) for (int k = 0; k < d.copias; k++) l.add(d.umaCopia());
        return l;
    }

    static List<List<Dados>> linhas(List<Dados> lista, int porLinha) {
        List<Dados> todas = expandir(lista);
        List<List<Dados>> linhas = new ArrayList<>();
        for (int i = 0; i < todas.size(); i += porLinha) {
            linhas.add(new ArrayList<>(todas.subList(i, Math.min(todas.size(), i + porLinha))));
        }
        return linhas;
    }

    // =====================================================================
    // ESC/POS (impressora termica de cupom)
    // =====================================================================
    static byte[] escPos(ConfigEtiqueta cfg, List<Dados> lista) throws Exception {
        termica.ConfigTermica t = termica.ConfigTermica.carregar();
        int col = Math.max(16, t.colunas);
        termica.EscPos p = new termica.EscPos(t.charset);
        p.inicializar().codePage(t.codePage);
        boolean cortaCada = "CADA".equals(cfg.corte);
        int total = 0;
        for (Dados d : lista) {
            for (int k = 0; k < d.copias; k++) {
                if (total > 0 && !cortaCada) p.alinhar(0).linha(repetir('-', col));
                p.alinhar(1);
                if (d.teste() || d.texto != null) {
                    escPosTexto(p, cfg, d, col);
                } else {
                    escPosProduto(p, cfg, d, col);
                }
                total++;
                if (cortaCada) p.avancar(3).cortar(t.corte);
                else p.linha();
            }
        }
        if (total == 0) return new byte[0];
        if (!cortaCada) {
            p.avancar(4);
            if ("FIM".equals(cfg.corte)) p.cortar(t.corte);
        }
        return p.bytes();
    }

    private static void escPosProduto(termica.EscPos p, ConfigEtiqueta cfg, Dados d, int col) throws Exception {
        if (cfg.descricao) {
            // altura dupla mantem a largura: cabe o mesmo numero de colunas
            p.negrito(true);
            if (cfg.descricaoGrande) p.tamanho(1, 2);
            for (String l : quebrar(d.descricao.toUpperCase(), col, cfg.linhasDescricao)) p.linha(l);
            p.tamanho(1, 1).negrito(false);
        }
        String linhaCod = linhaCodigo(cfg, d);
        if (!linhaCod.isEmpty()) {
            p.negrito(true).tamanho(linhaCod.length() * 2 <= col ? 2 : 1, 1);
            p.linha(linhaCod);
            p.tamanho(1, 1).negrito(false);
        }
        if (cfg.localizacao) {
            String loc = d.localizacao.isEmpty() ? "SEM LOCALIZACAO" : d.localizacao;
            for (String l : quebrar("Local: " + loc, col, 2)) p.linha(l);
        }
        if (cfg.codigoBarras && d.codigo > 0) {
            escPosBarras(p, cfg, String.valueOf(d.codigo), col);
        }
    }

    /** Texto livre (letra grande quando cabe) ou os testes da bobina. */
    private static void escPosTexto(termica.EscPos p, ConfigEtiqueta cfg, Dados d, int col) throws Exception {
        if (d.teste()) {
            p.linha(repetir('=', col)).negrito(true).linha(d.regua ? "TESTE DE DISTANCIA " + d.numero : "TESTE DE ETIQUETA")
                    .negrito(false).linha(col + " colunas").linha(repetir('=', col));
            return;
        }
        List<String> linhas = DesenhoEtiqueta.linhasTexto(d.texto);
        int maior = 0;
        for (String l : linhas) maior = Math.max(maior, l.length());
        int largura = maior * 2 <= col ? 2 : 1;
        int altura = linhas.size() <= 3 ? 2 : 1;
        p.negrito(true).tamanho(largura, altura);
        for (String l : linhas) {
            for (String q : quebrar(l.isEmpty() ? " " : l, col / largura, 3)) p.linha(q);
        }
        p.tamanho(1, 1).negrito(false);
        if (d.barras != null && !d.barras.isEmpty()) escPosBarras(p, cfg, d.barras, col);
    }

    private static void escPosBarras(termica.EscPos p, ConfigEtiqueta cfg, String conteudo, int col) throws Exception {
        if ("IMAGEM".equals(cfg.barrasModo)) {
            BitMatrix m = new Code128Writer().encode(conteudo, BarcodeFormat.CODE_128, 0, 1);
            p.imagem(m, col >= 42 ? 560 : 370, 60);
        } else {
            p.code128(conteudo, 2, 60);
        }
        p.linha();
    }

    // =====================================================================
    // ZPL (impressora de etiquetas)
    // =====================================================================
    static byte[] zpl(ConfigEtiqueta cfg, List<Dados> lista) {
        int w = mmParaPontos(cfg.larguraEtiquetaMm(), cfg.dpi);       // cada etiqueta (reduzida se varias por linha)
        int h = mmParaPontos(cfg.alturaMm, cfg.dpi);
        int n = cfg.colunas();
        int passo = mmParaPontos(cfg.larguraEtiquetaMm() + cfg.espacoColunasMm, cfg.dpi);   // da coluna 1 para a 2
        int larguraTotal = mmParaPontos(cfg.larguraLinhaMm(), cfg.dpi);
        String midia = zplMidia(cfg);
        StringBuilder z = new StringBuilder();
        int total = 0;

        if (n == 1) {
            // uma coluna: cada etiqueta vai com ^PQ (rapido, mesmo com muitas copias)
            List<Dados> validos = new ArrayList<>();
            for (Dados d : lista) if (d.copias > 0) validos.add(d);
            for (int i = 0; i < validos.size(); i++) {
                Dados d = validos.get(i);
                boolean ultimo = i == validos.size() - 1;
                if ("FIM".equals(cfg.corte) && ultimo && d.copias > 1) {
                    // corta so no fim: as copias menos a ultima sem cortar, a ultima com corte
                    zplFormato(z, cfg, midia, larguraTotal, h, "T", d.copias - 1, col -> zplCorpo(z, cfg, d, 0, w, h));
                    zplFormato(z, cfg, midia, larguraTotal, h, "C", 1, col -> zplCorpo(z, cfg, d, 0, w, h));
                } else {
                    String modo = "CADA".equals(cfg.corte) || ("FIM".equals(cfg.corte) && ultimo) ? "C" : "T";
                    zplFormato(z, cfg, midia, larguraTotal, h, modo, d.copias, col -> zplCorpo(z, cfg, d, 0, w, h));
                }
                total += d.copias;
            }
        } else {
            // varias colunas: cada LINHA do rolo e um formato com ate n etiquetas lado a lado
            List<List<Dados>> linhas = linhas(lista, n);
            for (int i = 0; i < linhas.size(); i++) {
                List<Dados> linha = linhas.get(i);
                boolean ultimo = i == linhas.size() - 1;
                String modo = "CADA".equals(cfg.corte) || ("FIM".equals(cfg.corte) && ultimo) ? "C" : "T";
                zplFormato(z, cfg, midia, larguraTotal, h, modo, 1, x -> {
                    for (int c = 0; c < linha.size(); c++) zplCorpo(z, cfg, linha.get(c), c * passo, w, h);
                });
                total += linha.size();
            }
        }
        return total == 0 ? new byte[0] : z.toString().getBytes(StandardCharsets.UTF_8);
    }

    private interface Corpo { void escrever(int x); }

    private static void zplFormato(StringBuilder z, ConfigEtiqueta cfg, String midia, int larguraTotal, int h,
                                   String corte, int copias, Corpo corpo) {
        z.append("^XA^CI28").append(midia).append("^MM").append(corte)
                .append("^PW").append(larguraTotal).append("^LL").append(alturaPagina(cfg, h)).append("^LH0,0");
        corpo.escrever(0);
        z.append("^PQ").append(Math.max(1, copias)).append(",0,1,N^XZ\n");
    }

    /** Tipo de midia (sensor): espaco entre etiquetas, marca preta ou papel continuo. */
    static String zplMidia(ConfigEtiqueta cfg) {
        if ("MARCA".equals(cfg.sensor)) return "^MNM";
        if (cfg.continuo()) return "^MNN";
        return "^MNY";
    }

    /** Papel continuo: a "pagina" inclui a distancia entre etiquetas; nos outros a impressora acha o espaco sozinha. */
    static int alturaPagina(ConfigEtiqueta cfg, int h) {
        return cfg.continuo() ? h + mmParaPontos(cfg.distanciaMm, cfg.dpi) : h;
    }

    /** Conteudo de UMA etiqueta a partir da coluna ox (em pontos). */
    private static void zplCorpo(StringBuilder z, ConfigEtiqueta cfg, Dados d, int ox, int w, int h) {
        if (d.moldura || d.regua || d.texto != null) {
            zplTextoOuTeste(z, cfg, d, ox, w, h);
            return;
        }
        int x = ox + cfg.margemX;
        int y = cfg.margemY;
        int util = Math.max(80, w - 2 * cfg.margemX);
        // layout desenhado para 50 x 30 mm a 203 dpi (400 x 240): escala pelo lado que limitar
        double esc = Math.min(h / 240.0, w / 400.0);
        int fDesc = (int) Math.round(26 * esc), fCod = (int) Math.round(30 * esc), fLoc = (int) Math.round(22 * esc);
        if (cfg.descricao) {
            z.append("^FO").append(x).append(',').append(y).append("^A0N,").append(fDesc).append(',').append(fDesc)
                    .append("^FB").append(util).append(',').append(cfg.linhasDescricao).append(",0,L,0")
                    .append("^FD").append(zplTexto(d.descricao.toUpperCase())).append("^FS");
            y += (fDesc + 2) * cfg.linhasDescricao + 4;
        }
        String linhaCod = linhaCodigo(cfg, d);
        if (!linhaCod.isEmpty()) {
            z.append("^FO").append(x).append(',').append(y).append("^A0N,").append(fCod).append(',').append(fCod)
                    .append("^FD").append(zplTexto(linhaCod)).append("^FS");
            y += fCod + 6;
        }
        if (cfg.localizacao) {
            String loc = d.localizacao.isEmpty() ? "SEM LOCALIZACAO" : d.localizacao;
            z.append("^FO").append(x).append(',').append(y).append("^A0N,").append(fLoc).append(',').append(fLoc)
                    .append("^FB").append(util).append(",1,0,L,0")
                    .append("^FDLocal: ").append(zplTexto(loc)).append("^FS");
            y += fLoc + 6;
        }
        if (cfg.codigoBarras && d.codigo > 0) {
            int alt = Math.max(30, h - y - cfg.margemY);
            // modulo 2 numa etiqueta estreita estoura a largura: usa 1
            int modulo = (String.valueOf(d.codigo).length() * 11 + 35) * 2 <= util ? 2 : 1;
            z.append("^FO").append(x).append(',').append(y).append("^BY").append(modulo).append(",3,").append(alt)
                    .append("^BCN,").append(alt).append(",N,N,N^FD").append(d.codigo).append("^FS");
        }
    }

    /** ZPL do texto livre (bloco centralizado, maior fonte que cabe), da moldura ou da regua. */
    private static void zplTextoOuTeste(StringBuilder z, ConfigEtiqueta cfg, Dados d, int ox, int w, int h) {
        int x = ox + cfg.margemX, y = cfg.margemY;
        int util = Math.max(80, w - 2 * cfg.margemX), alt = Math.max(40, h - 2 * cfg.margemY);
        if (d.moldura) {
            int e = Math.max(2, w / 160);
            caixa(z, ox + e, e, w - 2 * e, h - 2 * e, e);
            int f = Math.max(20, h / 7);
            texto(z, ox, (int) (h * 0.18), w, f, DesenhoEtiqueta.medida(cfg) + " mm");
            texto(z, ox, (int) (h * 0.72), w, Math.max(16, h / 11), "TESTE DE MEDIDA");
            int cx = ox + w / 2, cy = h / 2, t = Math.min(w, h) / 12;
            caixa(z, cx - t, cy, 2 * t, 0, 2);
            caixa(z, cx, cy - t, 0, 2 * t, 2);
            return;
        }
        if (d.regua) {
            double pmm = cfg.dpi / 25.4;
            caixa(z, ox, 0, w, h, 2);
            // regua em cima (mm) e na esquerda; traco maior a cada 5 mm, numero a cada 10 mm
            for (int mm = 1; mm < cfg.larguraEtiquetaMm(); mm++) {
                int px = ox + (int) Math.round(mm * pmm);
                int tam = mm % 10 == 0 ? (int) (4 * pmm) : mm % 5 == 0 ? (int) (2.5 * pmm) : (int) (1.2 * pmm);
                caixa(z, px, 0, 0, tam, 1);
                if (mm % 10 == 0) z.append("^FO").append(px - 8).append(',').append((int) (4.3 * pmm))
                        .append("^A0N,18,18^FD").append(mm).append("^FS");
            }
            for (int mm = 1; mm < cfg.alturaMm; mm++) {
                int py = (int) Math.round(mm * pmm);
                int tam = mm % 10 == 0 ? (int) (4 * pmm) : mm % 5 == 0 ? (int) (2.5 * pmm) : (int) (1.2 * pmm);
                caixa(z, ox, py, tam, 0, 1);
            }
            int f = Math.max(22, h / 5);
            texto(z, ox, (int) (h * 0.36), w, f, String.valueOf(d.numero));
            texto(z, ox, (int) (h * 0.70), w, Math.max(14, h / 13),
                    DesenhoEtiqueta.medida(cfg) + " mm  dist. " + fmt(cfg.distanciaMm) + " mm");
            return;
        }
        List<String> linhas = DesenhoEtiqueta.linhasTexto(d.texto);
        boolean temBarras = d.barras != null && !d.barras.isEmpty();
        int altTexto = temBarras ? (int) (alt * 0.62) : alt;
        int maior = 1;
        for (String l : linhas) maior = Math.max(maior, l.length());
        // fonte 0 do ZPL: largura ~ 0,6 da altura
        int f = Math.min(altTexto / linhas.size() - 4, (int) (util / (maior * 0.6)));
        f = Math.max(14, Math.min(f, 200));
        int bloco = (f + 4) * linhas.size();
        int yTexto = y + Math.max(0, (altTexto - bloco) / 2);
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < linhas.size(); i++) t.append(i == 0 ? "" : "\\&").append(zplTexto(linhas.get(i)));
        z.append("^FO").append(x).append(',').append(yTexto).append("^A0N,").append(f).append(',').append(f)
                .append("^FB").append(util).append(',').append(linhas.size()).append(",4,C,0^FD").append(t).append("^FS");
        if (temBarras) {
            int ab = Math.max(30, (int) (alt * 0.30));
            int largBarras = (d.barras.length() * 11 + 35) * 2;      // estimativa do CODE 128 com modulo 2
            int bx = x + Math.max(0, (util - largBarras) / 2);
            z.append("^FO").append(bx).append(',').append(y + altTexto + (int) (alt * 0.05)).append("^BY2,3,").append(ab)
                    .append("^BCN,").append(ab).append(",N,N,N^FD").append(zplTexto(d.barras)).append("^FS");
        }
    }

    private static void caixa(StringBuilder z, int x, int y, int w, int h, int esp) {
        z.append("^FO").append(x).append(',').append(y).append("^GB").append(w).append(',').append(h).append(',').append(esp)
                .append("^FS");
    }

    private static void texto(StringBuilder z, int x, int y, int largura, int fonte, String s) {
        z.append("^FO").append(x).append(',').append(y).append("^A0N,").append(fonte).append(',').append(fonte)
                .append("^FB").append(largura).append(",1,0,C,0^FD").append(zplTexto(s)).append("^FS");
    }

    static String fmt(double mm) {
        return mm == Math.rint(mm) ? String.valueOf((long) mm) : String.valueOf(mm).replace('.', ',');
    }

    static int mmParaPontos(double mm, int dpi) {
        return (int) Math.round(mm * dpi / 25.4);
    }

    /** ^ e ~ sao comandos no ZPL (troca por espaco); \\ vira / para nao virar quebra de linha no ^FB. */
    static String zplTexto(String s) {
        return s == null ? "" : s.replace('^', ' ').replace('~', ' ').replace('\\', '/').replace('\n', ' ').replace('\r', ' ');
    }

    // =====================================================================
    static String linhaCodigo(ConfigEtiqueta cfg, Dados d) {
        StringBuilder sb = new StringBuilder();
        if (cfg.codigo) sb.append("Cod: ").append(d.codigo);
        if (cfg.controle) sb.append(sb.length() > 0 ? "  " : "").append("Ctrl: ").append(d.controle);
        return sb.toString();
    }

    /** Quebra em palavras, ate maxLinhas (a ultima e cortada se nao couber). Sem acentos para a termica. */
    static List<String> quebrar(String texto, int col, int maxLinhas) {
        String s = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("\\s+", " ").trim();
        List<String> linhas = new ArrayList<>();
        StringBuilder atual = new StringBuilder();
        for (String palavra : s.split(" ")) {
            if (palavra.isEmpty()) continue;
            while (palavra.length() > col) { // palavra maior que a linha
                if (atual.length() > 0) { linhas.add(atual.toString()); atual.setLength(0); }
                linhas.add(palavra.substring(0, col));
                palavra = palavra.substring(col);
            }
            if (atual.length() + palavra.length() + (atual.length() > 0 ? 1 : 0) > col) {
                linhas.add(atual.toString());
                atual.setLength(0);
            }
            if (atual.length() > 0) atual.append(' ');
            atual.append(palavra);
        }
        if (atual.length() > 0) linhas.add(atual.toString());
        if (linhas.isEmpty()) linhas.add("");
        return linhas.size() > maxLinhas ? new ArrayList<>(linhas.subList(0, maxLinhas)) : linhas;
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
