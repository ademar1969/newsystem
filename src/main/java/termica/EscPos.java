package termica;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/** Montador de comandos ESC/POS (compatível com Epson, Elgin, Bematech, Tanca...) */
public class EscPos {

    private final ByteArrayOutputStream o = new ByteArrayOutputStream();
    private final Charset cs;

    public EscPos(String charset) {
        Charset c;
        try {
            c = Charset.forName(charset);
        } catch (Exception e) {
            c = Charset.forName("windows-1252");
        }
        this.cs = c;
    }

    public EscPos raw(int... bytes) {
        for (int b : bytes) o.write(b);
        return this;
    }

    public EscPos inicializar() {
        return raw(0x1B, 0x40);
    }

    public EscPos codePage(int n) {
        return raw(0x1B, 0x74, n);
    }

    /** 0 esquerda, 1 centro, 2 direita */
    public EscPos alinhar(int a) {
        return raw(0x1B, 0x61, a);
    }

    public EscPos negrito(boolean on) {
        return raw(0x1B, 0x45, on ? 1 : 0);
    }

    /** largura e altura de 1 a 8 */
    public EscPos tamanho(int larg, int alt) {
        return raw(0x1D, 0x21, ((larg - 1) << 4) | (alt - 1));
    }

    public EscPos fonteB(boolean on) {
        return raw(0x1B, 0x4D, on ? 1 : 0);
    }

    public EscPos texto(String s) {
        byte[] b = s.getBytes(cs);
        o.write(b, 0, b.length);
        return this;
    }

    public EscPos linha(String s) {
        texto(s);
        return raw(0x0A);
    }

    public EscPos linha() {
        return raw(0x0A);
    }

    public EscPos avancar(int linhas) {
        return raw(0x1B, 0x64, linhas);
    }

    public EscPos cortar(String modo) {
        if ("ESCM".equalsIgnoreCase(modo)) {
            return raw(0x1B, 0x6D);
        }
        return raw(0x1D, 0x56, 0x42, 0x00);
    }

    public EscPos gaveta() {
        return raw(0x1B, 0x70, 0x00, 0x19, 0xFA);
    }

    /** QR Code nativo da impressora (GS ( k) */
    public EscPos qrNativo(String dados, int modulo) {
        byte[] d = dados.getBytes(StandardCharsets.UTF_8);
        int len = d.length + 3;
        int m = Math.max(1, Math.min(16, modulo));
        raw(0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00);      // modelo 2
        raw(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, m);               // tamanho do módulo
        raw(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x31);            // correção de erro M
        raw(0x1D, 0x28, 0x6B, len & 0xFF, (len >> 8) & 0xFF, 0x31, 0x50, 0x30); // armazena
        o.write(d, 0, d.length);
        raw(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30);            // imprime
        return this;
    }

    /** QR Code como imagem raster (GS v 0). Funciona em impressoras sem QR nativo. */
    public EscPos qrImagem(String dados, int larguraPx) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 0);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            BitMatrix m = new QRCodeWriter().encode(dados, BarcodeFormat.QR_CODE, 0, 0, hints);
            int modulos = m.getWidth();
            int escala = Math.max(1, larguraPx / modulos);
            int tam = modulos * escala;
            int wb = (tam + 7) / 8;
            raw(0x1D, 0x76, 0x30, 0x00, wb & 0xFF, (wb >> 8) & 0xFF, tam & 0xFF, (tam >> 8) & 0xFF);
            for (int y = 0; y < tam; y++) {
                for (int xb = 0; xb < wb; xb++) {
                    int v = 0;
                    for (int bit = 0; bit < 8; bit++) {
                        int x = xb * 8 + bit;
                        boolean preto = x < tam && m.get(x / escala, y / escala);
                        if (preto) v |= 0x80 >> bit;
                    }
                    o.write(v);
                }
            }
        } catch (WriterException e) {
            throw new IllegalStateException("Falha ao gerar QR Code: " + e.getMessage(), e);
        }
        return this;
    }

    /**
     * Código de barras (ou outra matriz de 1 linha) como imagem raster (GS v 0).
     * Cada barra fina ocupa o maior número de pontos que cabe em {@code larguraMaxPx} (1 a 4).
     * Funciona em qualquer impressora ESC/POS, mesmo sem o comando nativo de código de barras.
     */
    public EscPos imagem(BitMatrix barras, int larguraMaxPx, int alturaPx) {
        int modulos = barras.getWidth() + 20;                       // + zona de silêncio
        int esc = Math.max(1, Math.min(4, larguraMaxPx / modulos));
        int larg = modulos * esc;
        int wb = (larg + 7) / 8;
        int alt = Math.max(8, alturaPx);
        byte[] linha = new byte[wb];
        for (int x = 0; x < barras.getWidth(); x++) {
            if (!barras.get(x, 0)) continue;
            for (int k = 0; k < esc; k++) {
                int px = (x + 10) * esc + k;
                linha[px / 8] |= (byte) (0x80 >> (px % 8));
            }
        }
        raw(0x1D, 0x76, 0x30, 0x00, wb & 0xFF, (wb >> 8) & 0xFF, alt & 0xFF, (alt >> 8) & 0xFF);
        for (int y = 0; y < alt; y++) o.write(linha, 0, wb);
        return this;
    }

    /**
     * Código de barras CODE 128 nativo da impressora (GS k 73), sem os números embaixo
     * (o número é impresso em texto grande logo depois).
     * @param largura 2 a 6 (largura da barra fina em pontos)
     * @param altura  em pontos (1 a 255)
     */
    public EscPos code128(String dados, int largura, int altura) {
        byte[] d = ("{B" + dados).getBytes(StandardCharsets.US_ASCII);
        raw(0x1D, 0x48, 0x00);                                  // HRI: não imprime os números
        raw(0x1D, 0x68, Math.max(1, Math.min(255, altura)));     // altura
        raw(0x1D, 0x77, Math.max(2, Math.min(6, largura)));      // largura
        raw(0x1D, 0x6B, 73, d.length);                           // CODE 128
        o.write(d, 0, d.length);
        return this;
    }

    public byte[] bytes() {
        return o.toByteArray();
    }
}
