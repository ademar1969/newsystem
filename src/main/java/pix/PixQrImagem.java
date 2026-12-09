package pix;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.EnumMap;
import java.util.Map;

/** Gera a imagem do QR Code PIX (tela) e o cupom para a impressora termica. */
public final class PixQrImagem {

    private PixQrImagem() { }

    public static BufferedImage gerar(String payload, int tamanhoPx) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 2);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        BitMatrix m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, tamanhoPx, tamanhoPx, hints);
        BufferedImage img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < m.getHeight(); y++) {
            for (int x = 0; x < m.getWidth(); x++) {
                img.setRGB(x, y, m.get(x, y) ? 0x000000 : 0xFFFFFF);
            }
        }
        return img;
    }

    /** Imprime o QR na termica configurada (cliente paga lendo o papel). */
    public static void imprimirNaTermica(PixConta conta, String payload, BigDecimal valor, String txid) throws Exception {
        termica.ConfigTermica c = termica.ImpressoraTermica.config();
        termica.EscPos p = new termica.EscPos(c.charset);
        p.inicializar().codePage(c.codePage).alinhar(1);
        p.negrito(true).tamanho(2, 2).linha("PAGAMENTO VIA PIX").negrito(false).tamanho(1, 1);
        p.linha(conta.nomeRecebedor);
        p.linha(conta.bancoNome + " - " + conta.contaFormatada());
        p.linha();
        p.negrito(true).tamanho(2, 2).linha("R$ " + new DecimalFormat("#,##0.00", PixConta.BR).format(valor)).negrito(false).tamanho(1, 1);
        p.linha();
        if ("IMAGEM".equalsIgnoreCase(c.qrModo)) p.qrImagem(payload, 300);
        else p.qrNativo(payload, Math.max(4, c.qrTamanho));
        p.linha();
        p.fonteB(true).linha("Abra o app do seu banco, escolha PIX >").linha("Pagar com QR Code e aponte a camera.");
        p.linha("ID: " + txid).fonteB(c.fonteB);
        p.avancar(4).cortar(c.corte);
        termica.ImpressoraTermica.enviar(c, p.bytes());
    }
}
