package pix;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;

/**
 * Monta o "Pix Copia e Cola" (BR Code / EMV-QRCPS-MPM) conforme o Manual de Padroes
 * para Iniciacao do Pix do Banco Central.
 *
 *  - dinamico: usa a URL (location) devolvida pelo banco na cobranca (tag 26.25)
 *  - estatico: usa a chave PIX (tag 26.01) + valor + txid (sem baixa automatica)
 *
 * O CRC16 (tag 63) e CRC-16/CCITT-FALSE (polinomio 0x1021, inicial 0xFFFF).
 */
public final class PixBrCode {

    private static final String GUI = "br.gov.bcb.pix";

    private PixBrCode() { }

    /** QR estatico com chave, valor e identificador (txid ate 25 caracteres alfanumericos). */
    public static String estatico(String chave, String nome, String cidade, BigDecimal valor, String txid, String descricao) {
        StringBuilder conta = new StringBuilder();
        conta.append(campo("00", GUI));
        conta.append(campo("01", chave));
        if (descricao != null && !descricao.trim().isEmpty()) {
            String d = limpar(descricao, 99 - 4 - GUI.length() - 4 - chave.length() - 4);
            if (!d.isEmpty()) conta.append(campo("02", d));
        }
        String id = txid == null ? "" : txid.replaceAll("[^A-Za-z0-9]", "");
        if (id.isEmpty()) id = "***";
        if (id.length() > 25) id = id.substring(0, 25);
        return montar(conta.toString(), nome, cidade, valor, id, false);
    }

    /** QR dinamico a partir da location devolvida pelo banco (sem "https://"). */
    public static String dinamico(String location, String nome, String cidade, BigDecimal valor) {
        String loc = location == null ? "" : location.trim().replaceFirst("(?i)^https?://", "");
        String conta = campo("00", GUI) + campo("25", loc);
        return montar(conta, nome, cidade, valor, "***", true);
    }

    private static String montar(String contaInfo, String nome, String cidade, BigDecimal valor, String txid, boolean dinamico) {
        StringBuilder p = new StringBuilder();
        p.append(campo("00", "01"));                 // Payload Format Indicator
        if (dinamico) p.append(campo("01", "12"));   // Point of Initiation: 12 = uso unico
        p.append(campo("26", contaInfo));            // Merchant Account Information - PIX
        p.append(campo("52", "0000"));               // Merchant Category Code
        p.append(campo("53", "986"));                // Moeda: BRL
        if (valor != null && valor.signum() > 0) {
            p.append(campo("54", valor.setScale(2, RoundingMode.HALF_UP).toPlainString()));
        }
        p.append(campo("58", "BR"));
        p.append(campo("59", limpar(nome, 25)));
        p.append(campo("60", limpar(cidade, 15)));
        p.append(campo("62", campo("05", txid)));    // Additional Data: txid
        p.append("6304");
        return p + crc16(p.toString());
    }

    static String campo(String id, String valor) {
        String v = valor == null ? "" : valor;
        if (v.length() > 99) throw new IllegalArgumentException("Campo " + id + " do BR Code passou de 99 caracteres.");
        return id + String.format("%02d", v.length()) + v;
    }

    /** Remove acentos e caracteres fora do padrao, corta no tamanho maximo. */
    static String limpar(String s, int max) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = t.replaceAll("[^A-Za-z0-9 .,\\-/@&]", "").replaceAll("\\s+", " ").trim().toUpperCase();
        if (max > 0 && t.length() > max) t = t.substring(0, max).trim();
        return t;
    }

    /** CRC-16/CCITT-FALSE em hexadecimal (4 digitos, maiusculo). */
    public static String crc16(String dados) {
        int crc = 0xFFFF;
        byte[] bytes = dados.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte b : bytes) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return String.format("%04X", crc);
    }

    /** Confere o CRC de um copia-e-cola. */
    public static boolean crcValido(String payload) {
        if (payload == null || payload.length() < 8) return false;
        String corpo = payload.substring(0, payload.length() - 4);
        return corpo.endsWith("6304") && crc16(corpo).equalsIgnoreCase(payload.substring(payload.length() - 4));
    }
}
