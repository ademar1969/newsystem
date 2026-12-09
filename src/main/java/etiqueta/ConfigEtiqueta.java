package etiqueta;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Configuracao da etiqueta de identificacao de produto (config/etiqueta.properties).
 *
 * Campos impressos: descricao, codigo_produto, controle e localizacao (+ codigo de barras opcional).
 * Formatos:
 *   ESCPOS - impressora termica de cupom (bobina 80 / 58 mm), mesma configuracao do menu Impressora Termica
 *   ZPL    - impressora de etiquetas (Zebra, Elgin L42 Pro em ZPL, Argox em modo ZPL...), etiqueta em mm
 */
public class ConfigEtiqueta {

    public static final Path ARQUIVO = Paths.get("config", "etiqueta.properties");

    /** ESCPOS (termica de cupom) | ZPL (impressora de etiquetas) | WINDOWS (driver grafico do Windows) */
    public String formato = "ESCPOS";

    // ---- campos ----
    public boolean descricao = true;
    public boolean codigo = true;
    public boolean controle = true;
    public boolean localizacao = true;
    /** CODE 128 com o codigo_produto */
    public boolean codigoBarras = true;
    /** descricao em fonte grande (ESC/POS: altura dupla) */
    public boolean descricaoGrande = true;
    /** linhas maximas da descricao */
    public int linhasDescricao = 2;

    // ---- conexao ----
    /** MESMA = impressora termica configurada no sistema | SPOOLER = outra impressora do Windows | REDE = IP:porta */
    public String conexao = "MESMA";
    public String impressora = "";
    public String ip = "192.168.0.60";
    public int porta = 9100;

    // ---- ESC/POS ----
    /** true = corta o papel depois de cada etiqueta; false = linha tracejada entre elas e corte no final */
    public boolean cortarCada = true;
    /** NATIVO (GS k) ou IMAGEM (raster) para impressoras sem codigo de barras nativo */
    public String barrasModo = "NATIVO";

    // ---- ZPL ----
    public int larguraMm = 50;
    public int alturaMm = 30;
    public int dpi = 203;
    /** deslocamento horizontal / vertical em pontos (ajuste fino) */
    // ---- corte, colunas e distancia entre etiquetas ----
    /** NAO (nao corta) | FIM (corta no fim da impressao) | CADA (corta depois de cada etiqueta / linha) */
    public String corte = "CADA";
    /** Etiquetas lado a lado no rolo (1 a 6). */
    public int porLinha = 1;
    /** Espaco entre as colunas de etiquetas, em mm. */
    public double espacoColunasMm = 2;
    /** Distancia (espaco) entre uma etiqueta e a proxima, em mm. */
    public double distanciaMm = 3;
    /** GAP (espaco entre etiquetas) | MARCA (marca preta) | CONTINUO (papel continuo) */
    public String sensor = "GAP";

    public int margemX = 16;
    public int margemY = 12;

    public static ConfigEtiqueta carregar() {
        ConfigEtiqueta c = new ConfigEtiqueta();
        if (!Files.exists(ARQUIVO)) return c;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(ARQUIVO)) {
            p.load(in);
        } catch (Exception e) {
            System.err.println("Não foi possível ler " + ARQUIVO + ": " + e.getMessage());
            return c;
        }
        c.formato = p.getProperty("formato", c.formato).trim().toUpperCase();
        c.descricao = bool(p, "descricao", c.descricao);
        c.codigo = bool(p, "codigo", c.codigo);
        c.controle = bool(p, "controle", c.controle);
        c.localizacao = bool(p, "localizacao", c.localizacao);
        c.codigoBarras = bool(p, "codigoBarras", c.codigoBarras);
        c.descricaoGrande = bool(p, "descricaoGrande", c.descricaoGrande);
        c.linhasDescricao = inteiro(p, "linhasDescricao", c.linhasDescricao);
        c.conexao = p.getProperty("conexao", c.conexao).trim().toUpperCase();
        c.impressora = p.getProperty("impressora", c.impressora);
        c.ip = p.getProperty("ip", c.ip);
        c.porta = inteiro(p, "porta", c.porta);
        c.cortarCada = bool(p, "cortarCada", c.cortarCada);
        c.barrasModo = p.getProperty("barrasModo", c.barrasModo).trim().toUpperCase();
        c.larguraMm = inteiro(p, "larguraMm", c.larguraMm);
        c.alturaMm = inteiro(p, "alturaMm", c.alturaMm);
        c.dpi = inteiro(p, "dpi", c.dpi);
        c.margemX = inteiro(p, "margemX", c.margemX);
        c.margemY = inteiro(p, "margemY", c.margemY);
        String corte = p.getProperty("corte");
        c.corte = corte == null ? (c.cortarCada ? "CADA" : "FIM") : corte.trim().toUpperCase();
        if (!c.corte.matches("NAO|FIM|CADA")) c.corte = "CADA";
        c.cortarCada = "CADA".equals(c.corte);
        c.porLinha = Math.max(1, Math.min(6, inteiro(p, "porLinha", c.porLinha)));
        c.espacoColunasMm = decimal(p, "espacoColunasMm", c.espacoColunasMm);
        c.distanciaMm = decimal(p, "distanciaMm", c.distanciaMm);
        c.sensor = p.getProperty("sensor", c.sensor).trim().toUpperCase();
        if (!c.sensor.matches("GAP|MARCA|CONTINUO")) c.sensor = "GAP";
        c.linhasDescricao = Math.max(1, Math.min(3, c.linhasDescricao));
        return c;
    }

    public void salvar() throws Exception {
        Properties p = new Properties();
        p.setProperty("formato", formato);
        p.setProperty("descricao", String.valueOf(descricao));
        p.setProperty("codigo", String.valueOf(codigo));
        p.setProperty("controle", String.valueOf(controle));
        p.setProperty("localizacao", String.valueOf(localizacao));
        p.setProperty("codigoBarras", String.valueOf(codigoBarras));
        p.setProperty("descricaoGrande", String.valueOf(descricaoGrande));
        p.setProperty("linhasDescricao", String.valueOf(linhasDescricao));
        p.setProperty("conexao", conexao);
        p.setProperty("impressora", impressora == null ? "" : impressora);
        p.setProperty("ip", ip == null ? "" : ip);
        p.setProperty("porta", String.valueOf(porta));
        p.setProperty("cortarCada", String.valueOf("CADA".equals(corte)));
        p.setProperty("barrasModo", barrasModo);
        p.setProperty("larguraMm", String.valueOf(larguraMm));
        p.setProperty("alturaMm", String.valueOf(alturaMm));
        p.setProperty("dpi", String.valueOf(dpi));
        p.setProperty("margemX", String.valueOf(margemX));
        p.setProperty("margemY", String.valueOf(margemY));
        p.setProperty("corte", corte);
        p.setProperty("porLinha", String.valueOf(porLinha));
        p.setProperty("espacoColunasMm", String.valueOf(espacoColunasMm));
        p.setProperty("distanciaMm", String.valueOf(distanciaMm));
        p.setProperty("sensor", sensor);
        Files.createDirectories(ARQUIVO.getParent());
        try (OutputStream out = Files.newOutputStream(ARQUIVO)) {
            p.store(out, "Etiqueta de identificacao de produto (NewSystem)");
        }
    }

    public boolean zpl() {
        return "ZPL".equals(formato);
    }

    /** Impressao grafica pelo driver da impressora no Windows (qualquer impressora de etiquetas ou comum). */
    public boolean grafico() {
        return "WINDOWS".equals(formato);
    }

    /** Formatos em que a etiqueta tem tamanho fixo (largura x altura em mm). */
    public boolean usaTamanho() {
        return zpl() || grafico();
    }

    /** Copia independente (para a tela editar sem mexer na configuracao em uso). */
    public ConfigEtiqueta copia() {
        ConfigEtiqueta c = new ConfigEtiqueta();
        c.formato = formato; c.descricao = descricao; c.codigo = codigo; c.controle = controle; c.localizacao = localizacao;
        c.codigoBarras = codigoBarras; c.descricaoGrande = descricaoGrande; c.linhasDescricao = linhasDescricao;
        c.conexao = conexao; c.impressora = impressora; c.ip = ip; c.porta = porta; c.cortarCada = cortarCada;
        c.barrasModo = barrasModo; c.larguraMm = larguraMm; c.alturaMm = alturaMm; c.dpi = dpi; c.margemX = margemX; c.margemY = margemY;
        c.corte = corte; c.porLinha = porLinha; c.espacoColunasMm = espacoColunasMm; c.distanciaMm = distanciaMm; c.sensor = sensor;
        return c;
    }

    /** Etiquetas por linha valem so para etiqueta de tamanho fixo (ZPL / driver do Windows). */
    public int colunas() {
        return usaTamanho() ? Math.max(1, Math.min(6, porLinha)) : 1;
    }

    /**
     * REGRA: a largura informada (larguraMm) e o ESPACO TOTAL da linha (a largura do rolo / da etiqueta).
     * Com mais de uma etiqueta por linha, elas sao organizadas dentro desse espaco: cada uma fica
     * (largura - espacos entre colunas) / colunas. Ex.: 70 mm, 2 por linha, 2 mm de espaco = 2 de 34 mm.
     */
    public double larguraLinhaMm() {
        return larguraMm;
    }

    /** Largura de CADA etiqueta (reduzida quando ha mais de uma por linha), em mm. */
    public double larguraEtiquetaMm() {
        int n = colunas();
        if (n <= 1) return larguraMm;
        return Math.max(5, (larguraMm - (n - 1) * Math.max(0, espacoColunasMm)) / n);
    }

    /** true quando a etiqueta sai menor que a largura informada (varias por linha). */
    public boolean reduzida() {
        return colunas() > 1;
    }

    /** Aviso para o usuario: quanto cada etiqueta vai ter. Vazio quando e 1 por linha. */
    public String avisoReducao() {
        if (!reduzida()) return "";
        return "Com " + colunas() + " etiquetas por linha, elas serão organizadas dentro dos " + larguraMm + " mm:\n"
                + "cada etiqueta será AJUSTADA / REDUZIDA para " + ImpressoraEtiqueta.fmt(Math.round(larguraEtiquetaMm() * 10) / 10.0)
                + " x " + alturaMm + " mm (espaço entre elas: " + ImpressoraEtiqueta.fmt(espacoColunasMm) + " mm).\n"
                + "Os textos e o código de barras diminuem para caber.";
    }

    public boolean continuo() {
        return "CONTINUO".equals(sensor);
    }

    private static double decimal(Properties p, String k, double padrao) {
        try {
            return Math.max(0, Double.parseDouble(p.getProperty(k, String.valueOf(padrao)).trim().replace(',', '.')));
        } catch (Exception e) {
            return padrao;
        }
    }

    /** Configuracao de conexao: parte da termica do sistema e troca o destino se for outra impressora. */
    public termica.ConfigTermica conexaoTermica() {
        termica.ConfigTermica t = termica.ConfigTermica.carregar();
        if ("SPOOLER".equals(conexao)) {
            t.modo = "SPOOLER";
            t.impressora = impressora == null ? "" : impressora.trim();
        } else if ("REDE".equals(conexao)) {
            t.modo = "REDE";
            t.ip = ip == null ? "" : ip.trim();
            t.portaIp = porta;
        }
        return t;
    }

    public String descricaoDestino() {
        String col = colunas() > 1 ? ", " + colunas() + " por linha de "
                + ImpressoraEtiqueta.fmt(Math.round(larguraEtiquetaMm() * 10) / 10.0) + " mm" : "";
        if (grafico()) return "Driver do Windows: " + impressora + "  (" + larguraMm + " x " + alturaMm + " mm" + col + ")";
        if (zpl()) return "ZPL " + larguraMm + " x " + alturaMm + " mm" + col + " - " + destinoConexao();
        return destinoConexao();
    }

    private String destinoConexao() {
        if ("SPOOLER".equals(conexao)) return "Impressora do Windows: " + impressora;
        if ("REDE".equals(conexao)) return "Rede " + ip + ":" + porta;
        return "Impressora térmica do sistema (" + termica.ConfigTermica.carregar() + ")";
    }

    private static boolean bool(Properties p, String k, boolean padrao) {
        String v = p.getProperty(k);
        return v == null ? padrao : Boolean.parseBoolean(v.trim());
    }

    private static int inteiro(Properties p, String k, int padrao) {
        try {
            return Integer.parseInt(p.getProperty(k, String.valueOf(padrao)).trim());
        } catch (Exception e) {
            return padrao;
        }
    }
}
