package termica;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Configuracao da impressora termica, salva em config/impressora.properties
 * (pasta de onde o sistema e iniciado). Mesmo arquivo/chaves do programa TesteImpressora:
 * a configuracao testada la vale aqui.
 */
public class ConfigTermica {

    public static final Path ARQUIVO = Paths.get("config", "impressora.properties");

    /** SPOOLER | USB | REDE | SERIAL */
    public String modo = "SPOOLER";
    public String marca = "ELGIN";
    /** Nome da impressora no Windows (modo SPOOLER) */
    public String impressora = "EPSON TM-T20-42C ReceiptE4";
    /** VID/PID em hexadecimal (modo USB). PID vazio = qualquer produto do fabricante */
    public String usbVid = "";
    public String usbPid = "";
    public String ip = "192.168.0.50";
    public int portaIp = 9100;
    public String serial = "COM3";
    public int baud = 115200;
    /** 48 = bobina 80mm fonte A | 32 = 58mm | 64 = 80mm fonte B */
    public int colunas = 48;
    public int codePage = 3;
    public String charset = "Cp860";
    /** NATIVO (comando GS ( k) ou IMAGEM (bitmap) */
    public String qrModo = "NATIVO";
    /** NATIVO: tamanho do módulo 1..16 | IMAGEM: largura em pixels */
    public int qrTamanho = 6;
    public boolean fonteB = false;
    /** GSV (GS V 66 0) ou ESCM (ESC m) */
    public String corte = "GSV";
    /** true = o sistema usa esta impressora (cupom NFC-e e botoes "Termica direta"). */
    public boolean ativa = true;

    public static ConfigTermica carregar() {
        ConfigTermica c = new ConfigTermica();
        if (!Files.exists(ARQUIVO)) return c;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(ARQUIVO)) {
            p.load(in);
        } catch (IOException e) {
            System.out.println("Não foi possível ler " + ARQUIVO + ": " + e.getMessage());
            return c;
        }
        c.modo = p.getProperty("modo", c.modo);
        c.marca = p.getProperty("marca", c.marca);
        c.impressora = p.getProperty("impressora", c.impressora);
        c.usbVid = p.getProperty("usbVid", c.usbVid);
        c.usbPid = p.getProperty("usbPid", c.usbPid);
        c.ip = p.getProperty("ip", c.ip);
        c.portaIp = inteiro(p.getProperty("portaIp"), c.portaIp);
        c.serial = p.getProperty("serial", c.serial);
        c.baud = inteiro(p.getProperty("baud"), c.baud);
        c.colunas = inteiro(p.getProperty("colunas"), c.colunas);
        c.codePage = inteiro(p.getProperty("codePage"), c.codePage);
        c.charset = p.getProperty("charset", c.charset);
        c.qrModo = p.getProperty("qrModo", c.qrModo);
        c.qrTamanho = inteiro(p.getProperty("qrTamanho"), c.qrTamanho);
        c.fonteB = Boolean.parseBoolean(p.getProperty("fonteB", String.valueOf(c.fonteB)));
        c.corte = p.getProperty("corte", c.corte);
        c.ativa = Boolean.parseBoolean(p.getProperty("ativa", "true"));
        return c;
    }

    /** true se o arquivo de configuracao existe nesta instalacao. */
    public static boolean existe() {
        return Files.isRegularFile(ARQUIVO);
    }

    public void salvar() throws IOException {
        Properties p = new Properties();
        p.setProperty("modo", modo);
        p.setProperty("marca", marca);
        p.setProperty("impressora", impressora);
        p.setProperty("usbVid", usbVid);
        p.setProperty("usbPid", usbPid);
        p.setProperty("ip", ip);
        p.setProperty("portaIp", String.valueOf(portaIp));
        p.setProperty("serial", serial);
        p.setProperty("baud", String.valueOf(baud));
        p.setProperty("colunas", String.valueOf(colunas));
        p.setProperty("codePage", String.valueOf(codePage));
        p.setProperty("charset", charset);
        p.setProperty("qrModo", qrModo);
        p.setProperty("qrTamanho", String.valueOf(qrTamanho));
        p.setProperty("fonteB", String.valueOf(fonteB));
        p.setProperty("corte", corte);
        p.setProperty("ativa", String.valueOf(ativa));
        Files.createDirectories(ARQUIVO.getParent());
        try (OutputStream out = Files.newOutputStream(ARQUIVO)) {
            p.store(out, "Configuracao da impressora termica (NewSystem)");
        }
    }

    private static int inteiro(String s, int padrao) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return padrao;
        }
    }

    @Override
    public String toString() {
        String destino;
        switch (modo) {
            case "USB":
                destino = "USB VID=" + (usbVid.isEmpty() ? "?" : usbVid) + " PID=" + (usbPid.isEmpty() ? "*" : usbPid);
                break;
            case "REDE":
                destino = "Rede " + ip + ":" + portaIp;
                break;
            case "SERIAL":
                destino = "Serial " + serial + " @" + baud;
                break;
            default:
                destino = "Spooler Windows (RAW): " + impressora;
        }
        return Marca.de(marca).nome + " | " + destino + " | " + colunas + " col | CP " + codePage
                + " | QR " + qrModo + "/" + qrTamanho + " | corte " + corte;
    }
}
