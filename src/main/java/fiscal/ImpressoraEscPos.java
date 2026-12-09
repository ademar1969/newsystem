package fiscal;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import javax.print.Doc;
import javax.print.DocFlavor;
import javax.print.DocPrintJob;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.SimpleDoc;
import javax.print.attribute.HashPrintRequestAttributeSet;

/**
 * Comandos ESC/POS (linguagem nativa das termicas Epson TM-T20/TM-T88 e compativeis)
 * enviados "em bruto" para a impressora instalada no Windows. Nao depende de DLL.
 * Com a impressora termica configurada (pacote termica), o envio, o QR Code e o corte
 * seguem aquela configuracao (USB direto, rede, serial ou fila RAW).
 */
public class ImpressoraEscPos {

    private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

    public ImpressoraEscPos iniciar() { return cmd(0x1B, 0x40); }

    /** 0 = esquerda, 1 = centro, 2 = direita. */
    public ImpressoraEscPos alinhar(int modo) { return cmd(0x1B, 0x61, modo); }

    public ImpressoraEscPos negrito(boolean on) { return cmd(0x1B, 0x45, on ? 1 : 0); }

    public ImpressoraEscPos grande(boolean on) { return cmd(0x1D, 0x21, on ? 0x11 : 0x00); }

    /** Texto sem acentos (evita caracteres trocados em qualquer tabela de codigos da impressora). */
    public ImpressoraEscPos texto(String s) {
        String t = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = t.replace('º', 'o').replace('ª', 'a').replaceAll("[^\\x20-\\x7E\\n]", "?");
        byte[] b = t.getBytes(StandardCharsets.US_ASCII);
        buf.write(b, 0, b.length);
        return this;
    }

    public ImpressoraEscPos linha(String s) { return texto(s).texto("\n"); }

    public ImpressoraEscPos avancar(int linhas) { return cmd(0x1B, 0x64, Math.max(0, Math.min(255, linhas))); }

    /** Corte parcial com avanco do papel (ESC m se a termica configurada usar esse corte). */
    public ImpressoraEscPos cortar() {
        termica.ConfigTermica t = termicaConfigurada();
        if (t != null && "ESCM".equalsIgnoreCase(t.corte)) return cmd(0x1B, 0x6D);
        return cmd(0x1D, 0x56, 0x42, 0x00);
    }

    /** Configuracao da impressora termica (modulo termica), ou null se nao configurada. */
    private static termica.ConfigTermica termicaConfigurada() {
        try {
            return termica.ImpressoraTermica.configurada() ? termica.ConfigTermica.carregar() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** QR Code modelo 2, correcao M. modulo = tamanho do ponto (1 a 16). */
    public ImpressoraEscPos qrCode(String dados, int modulo) {
        // Termica configurada: usa o modo/tamanho de QR testados nela (IMAGEM = impressoras sem QR nativo)
        termica.ConfigTermica t = termicaConfigurada();
        if (t != null) {
            if ("IMAGEM".equalsIgnoreCase(t.qrModo)) {
                try {
                    byte[] img = new termica.EscPos(t.charset).qrImagem(dados, Math.max(100, t.qrTamanho)).bytes();
                    buf.write(img, 0, img.length);
                    return this;
                } catch (Throwable e) {
                    System.err.println("[EscPos] QR como imagem falhou, usando o nativo: " + e.getMessage());
                }
            } else if (t.qrTamanho >= 1 && t.qrTamanho <= 16) {
                modulo = t.qrTamanho;
            }
        }
        byte[] d = dados.getBytes(StandardCharsets.UTF_8);
        cmd(0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00);           // modelo 2
        cmd(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, modulo);               // tamanho
        cmd(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x31);                 // correcao M
        int len = d.length + 3;
        cmd(0x1D, 0x28, 0x6B, len & 0xFF, (len >> 8) & 0xFF, 0x31, 0x50, 0x30); // armazena
        buf.write(d, 0, d.length);
        return cmd(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30);          // imprime
    }

    /** Codigo de barras Code 128 (conjunto B) com o texto legivel embaixo. */
    public ImpressoraEscPos code128(String dados) {
        byte[] d = ("{B" + dados).getBytes(StandardCharsets.US_ASCII);
        cmd(0x1D, 0x68, 80);     // altura (pontos)
        cmd(0x1D, 0x77, 2);      // largura do modulo
        cmd(0x1D, 0x48, 2);      // texto abaixo
        cmd(0x1D, 0x66, 0);      // fonte do texto
        cmd(0x1D, 0x6B, 73, d.length);
        buf.write(d, 0, d.length);
        return texto("\n");
    }

    public byte[] bytes() { return buf.toByteArray(); }

    private ImpressoraEscPos cmd(int... b) {
        for (int x : b) buf.write(x);
        return this;
    }

    /**
     * Envia para a impressora do Windows cujo nome contem 'nomeImpressora' (ex.: "TM-T20").
     * Vazio = impressora padrao.
     */
    public static void enviar(byte[] dados, String nomeImpressora) throws Exception {
        // Termica configurada (Cadastros > Impressora termica): envia direto por USB / rede / serial / fila RAW
        if (termica.ImpressoraTermica.configurada()) {
            termica.ImpressoraTermica.enviar(dados);
            return;
        }
        PrintService alvo = null;
        String nome = nomeImpressora == null ? "" : nomeImpressora.trim().toLowerCase();
        if (nome.isEmpty()) {
            alvo = PrintServiceLookup.lookupDefaultPrintService();
        } else {
            StringBuilder disponiveis = new StringBuilder();
            for (PrintService ps : PrintServiceLookup.lookupPrintServices(null, null)) {
                disponiveis.append("\n  - ").append(ps.getName());
                if (alvo == null && ps.getName().toLowerCase().contains(nome)) alvo = ps;
            }
            if (alvo == null) throw new Exception("Impressora \"" + nomeImpressora + "\" nao encontrada. Instaladas:" + disponiveis);
        }
        if (alvo == null) throw new Exception("Nenhuma impressora padrao configurada no Windows.");
        DocPrintJob job = alvo.createPrintJob();
        Doc doc = new SimpleDoc(dados, DocFlavor.BYTE_ARRAY.AUTOSENSE, null);
        job.print(doc, new HashPrintRequestAttributeSet());
    }
}
