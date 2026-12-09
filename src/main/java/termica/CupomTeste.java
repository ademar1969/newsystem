package termica;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Gera os bytes de cupons de teste (NFC-e em HOMOLOGAÇÃO, sem valor fiscal) */
public final class CupomTeste {

    private static final Locale BR = new Locale("pt", "BR");
    /** Mesma URL de consulta que está no InterfaceEpsonNF.xml (Sergipe) */
    private static final String URL_FISCO = "http://www.nfe.se.gov.br/portal/consultarNFCe.jsp";
    /** Chave de acesso FICTÍCIA com 44 dígitos */
    private static final String CHAVE = "28" + "2610" + "12345678000195" + "65" + "001" + "000000001" + "1" + "00000001" + "9";

    private CupomTeste() {
    }

    private static EscPos novo(ConfigTermica c) {
        EscPos p = new EscPos(c.charset);
        p.inicializar().codePage(c.codePage).fonteB(c.fonteB);
        return p;
    }

    // ------------------------------------------------------------------ teste simples
    public static byte[] simples(ConfigTermica c) {
        EscPos p = novo(c);
        int col = c.colunas;
        p.alinhar(1).negrito(true).tamanho(2, 2).linha("TESTE OK").tamanho(1, 1).negrito(false);
        p.linha(Marca.de(c.marca).nome + " - ESC/POS direto");
        p.linha(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()));
        p.alinhar(0).linha(repetir('-', col));
        p.linha("Acentuação: ÁÉÍÓÚ áéíóú ÃÕ ãõ Ç ç ÂÊÔ âêô À à");
        p.linha("Símbolos: R$ 1.234,56  ° ª º % & @ # ( ) / ");
        p.linha(repetir('=', col));
        p.negrito(true).linha("Negrito").negrito(false);
        p.tamanho(2, 1).linha("Largura x2").tamanho(1, 2).linha("Altura x2").tamanho(1, 1);
        p.linha(repetir('-', col));
        p.avancar(4).cortar(c.corte);
        return p.bytes();
    }

    // ------------------------------------------------------------------ code pages
    public static byte[] acentuacao(ConfigTermica c, int de, int ate) {
        EscPos p = novo(c);
        p.linha("TESTE DE CODE PAGE (ESC t n)");
        p.linha("Esperado: ÁÉÍÓÚ ÃÕ Ç áéíóú ãõ ç");
        p.linha(repetir('-', c.colunas));
        for (int n = de; n <= ate; n++) {
            p.codePage(n);
            p.texto("[" + n + "] ").linha("ÁÉÍÓÚ ÃÕ Ç áéíóú ãõ ç");
        }
        p.codePage(c.codePage);
        p.linha(repetir('-', c.colunas));
        p.linha("Use o numero [n] que saiu certo.");
        p.avancar(4).cortar(c.corte);
        return p.bytes();
    }

    // ------------------------------------------------------------------ somente QR
    public static byte[] soQr(ConfigTermica c) {
        EscPos p = novo(c);
        p.alinhar(1).linha("TESTE DE QR CODE (" + c.qrModo + ")").linha();
        qr(p, c, urlQr());
        p.linha().linha(urlQr().length() + " caracteres");
        p.avancar(4).cortar(c.corte);
        return p.bytes();
    }

    // ------------------------------------------------------------------ NFC-e
    public static byte[] nfce(ConfigTermica c) {
        EscPos p = novo(c);
        int col = c.colunas;
        String linhaSep = repetir('-', col);

        // Cabeçalho do emitente
        p.alinhar(1).negrito(true).linha("EMPRESA TESTE LTDA").negrito(false);
        p.linha("CNPJ: 12.345.678/0001-95");
        p.linha("RUA DE TESTE, 100 - CENTRO");
        p.linha("ARACAJU - SE");
        p.linha(linhaSep);
        p.negrito(true).linha("DANFE NFC-e").negrito(false);
        p.linha("Documento Auxiliar da Nota Fiscal");
        p.linha("de Consumidor Eletrônica");
        p.negrito(true).linha("*** EMITIDA EM HOMOLOGAÇÃO ***").linha("SEM VALOR FISCAL").negrito(false);
        p.alinhar(0).linha(linhaSep);

        // Itens
        String[][] itens = {
                {"7891000100103", "ÁGUA MINERAL SEM GÁS 500ML", "2", "UN", "3.50"},
                {"7891000200204", "PÃO FRANCÊS", "0.650", "KG", "14.90"},
                {"7891000300305", "REFRIGERANTE COLA LATA 350ML", "3", "UN", "5.25"},
                {"7891000400406", "AÇÚCAR REFINADO 1KG", "1", "UN", "4.99"}
        };
        p.negrito(true).linha(lr("COD  DESCRIÇÃO", "", col)).negrito(false);
        p.linha(lr("QTD UN x VL.UNIT", "VL.TOTAL", col));
        p.linha(linhaSep);
        double total = 0;
        int seq = 1;
        for (String[] it : itens) {
            double q = Double.parseDouble(it[2]);
            double vu = Double.parseDouble(it[4]);
            double vt = Math.round(q * vu * 100.0) / 100.0;
            total += vt;
            p.linha(truncar(String.format("%03d %s", seq++, it[1]), col));
            p.linha(lr(String.format(BR, "    %s %s x %,.2f", it[2], it[3], vu), String.format(BR, "%,.2f", vt), col));
        }
        total = Math.round(total * 100.0) / 100.0;
        double pago = 50.00;
        p.linha(linhaSep);
        p.linha(lr("QTD. TOTAL DE ITENS", String.valueOf(itens.length), col));
        p.negrito(true).linha(lr("VALOR TOTAL R$", String.format(BR, "%,.2f", total), col)).negrito(false);
        p.linha(lr("FORMA DE PAGAMENTO", "VALOR PAGO R$", col));
        p.linha(lr("Dinheiro", String.format(BR, "%,.2f", pago), col));
        p.linha(lr("Troco", String.format(BR, "%,.2f", pago - total), col));
        p.linha(lr("Trib.Aprox. Lei 12.741", String.format(BR, "R$ %,.2f", total * 0.1823), col));
        p.linha(linhaSep);

        // Consulta / chave
        p.alinhar(1).negrito(true).linha("Consulte pela Chave de Acesso em").negrito(false);
        p.linha(URL_FISCO);
        for (String l : chaveFormatada(col)) p.linha(l);
        p.linha(linhaSep);
        p.linha("CONSUMIDOR NÃO IDENTIFICADO");
        p.linha(linhaSep);
        p.negrito(true).linha("NFC-e nº 000000001 Série 001").negrito(false);
        p.linha(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()));
        p.linha("Protocolo de autorização: 328260000000001");
        p.linha(linhaSep);

        // QR Code
        p.linha("Consulta via leitor de QR Code").linha();
        qr(p, c, urlQr());
        p.linha();
        p.alinhar(1).linha("Teste de impressão - Elgin/Epson/Bematech/Tanca");
        p.alinhar(0);
        p.avancar(4).cortar(c.corte);
        return p.bytes();
    }

    public static byte[] gaveta() {
        return new EscPos("Cp860").inicializar().gaveta().bytes();
    }

    // ------------------------------------------------------------------ auxiliares
    private static void qr(EscPos p, ConfigTermica c, String dados) {
        p.alinhar(1);
        if ("IMAGEM".equalsIgnoreCase(c.qrModo)) {
            p.qrImagem(dados, Math.max(100, c.qrTamanho));
        } else {
            p.qrNativo(dados, c.qrTamanho);
        }
        p.linha();
        p.alinhar(0);
    }

    /** URL no formato da NFC-e: ?p=chave|versão|ambiente|idCSC|hash */
    private static String urlQr() {
        String parcial = CHAVE + "|2|2|1";
        return URL_FISCO + "?p=" + parcial + "|" + sha1(parcial + "CSC-DE-TESTE");
    }

    private static String sha1(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String[] chaveFormatada(int col) {
        StringBuilder atual = new StringBuilder();
        java.util.List<String> linhas = new java.util.ArrayList<>();
        for (int i = 0; i < CHAVE.length(); i += 4) {
            String g = CHAVE.substring(i, Math.min(i + 4, CHAVE.length()));
            if (atual.length() + g.length() + 1 > col && atual.length() > 0) {
                linhas.add(atual.toString());
                atual.setLength(0);
            }
            if (atual.length() > 0) atual.append(' ');
            atual.append(g);
        }
        if (atual.length() > 0) linhas.add(atual.toString());
        return linhas.toArray(new String[0]);
    }

    private static String repetir(char ch, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(ch);
        return sb.toString();
    }

    private static String truncar(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }

    /** esquerda + direita na mesma linha */
    private static String lr(String esq, String dir, int col) {
        int espaco = col - esq.length() - dir.length();
        if (espaco < 1) {
            esq = truncar(esq, Math.max(0, col - dir.length() - 1));
            espaco = Math.max(1, col - esq.length() - dir.length());
        }
        return esq + repetir(' ', espaco) + dir;
    }
}
