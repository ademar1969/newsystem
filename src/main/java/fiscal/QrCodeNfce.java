package fiscal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * QR Code e URL de consulta do DANFE NFC-e (emissao online, tpEmis = 1).
 *
 *  Versao 3 (NT 2025.001, padrao):  p = chave|3|tpAmb               (sem CSC e sem hash)
 *  Versao 2 (QRCODE_VERSAO=2):      p = chave|2|tpAmb|idCSC|SHA1(chave|2|tpAmb|idCSC + CSC)
 */
public final class QrCodeNfce {

    private QrCodeNfce() { }

    /** Enderecos da SEFAZ-SP. */
    public static String urlBaseQrCode(String ambiente) {
        return "2".equals(ambiente) ? "https://www.homologacao.nfce.fazenda.sp.gov.br/qrcode"
                : "https://www.nfce.fazenda.sp.gov.br/qrcode";
    }

    public static String urlConsulta(String ambiente) {
        return "2".equals(ambiente) ? "https://www.homologacao.nfce.fazenda.sp.gov.br/consulta"
                : "https://www.nfce.fazenda.sp.gov.br/consulta";
    }

    /** QR Code na versao configurada (QRCODE_VERSAO). A versao 2 exige CSC_ID e CSC. */
    public static String gerar(String chave, String ambiente) {
        if ("2".equals(ConfigFiscal.QRCODE_VERSAO)) {
            String v2 = calcularV2(chave, ambiente, ConfigFiscal.CSC_ID, ConfigFiscal.CSC);
            if (v2.isEmpty()) {
                throw new IllegalStateException("QR Code versao 2 exige CSC_ID e CSC no emitente.properties "
                        + "(ou use QRCODE_VERSAO=3, que dispensa o CSC).");
            }
            return v2;
        }
        return calcularV3(chave, ambiente);
    }

    /** QR Code versao 3 (emissao online): nao usa CSC. */
    public static String calcularV3(String chave, String ambiente) {
        return urlBaseQrCode(ambiente) + "?p=" + chave + "|3|" + ambiente;
    }

    /** QR Code versao 2 calculado com o CSC. Retorna "" se nao houver CSC configurado. */
    public static String calcularV2(String chave, String ambiente, String cscId, String csc) {
        if (chave == null || chave.length() != 44 || csc == null || csc.trim().isEmpty()
                || cscId == null || cscId.trim().isEmpty()) return "";
        try {
            String idToken = String.valueOf(Integer.parseInt(cscId.trim())); // sem zeros a esquerda
            String parametros = chave + "|2|" + ambiente + "|" + idToken;
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] h = sha1.digest((parametros + csc.trim()).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : h) hex.append(String.format("%02X", b));
            return urlBaseQrCode(ambiente) + "?p=" + parametros + "|" + hex;
        } catch (Exception e) {
            return "";
        }
    }

    /** Texto de <tag>...</tag> (primeira ocorrencia), sem CDATA. "" se nao existir. */
    public static String tag(String xml, String tag) {
        if (xml == null) return "";
        int i = xml.indexOf("<" + tag + ">");
        if (i < 0) return "";
        int f = xml.indexOf("</" + tag + ">", i);
        if (f < 0) return "";
        String v = xml.substring(i + tag.length() + 2, f).trim();
        if (v.startsWith("<![CDATA[")) v = v.substring(9, v.length() - (v.endsWith("]]>") ? 3 : 0));
        return v.replace("&amp;", "&").trim();
    }
}
