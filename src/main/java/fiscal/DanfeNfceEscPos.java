package fiscal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Layout do DANFE NFC-e para impressora termica 80 mm (ESC/POS). */
public final class DanfeNfceEscPos {

    private static final DecimalFormat D2 = new DecimalFormat("#,##0.00", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));
    private static final DecimalFormat D3 = new DecimalFormat("#,##0.###", new DecimalFormatSymbols(Locale.forLanguageTag("pt-BR")));

    private DanfeNfceEscPos() { }

    /** Monta e envia para a impressora configurada (IMPRESSORA_NFCE; vazio = padrao do Windows). */
    public static void imprimir(CupomNfce c) throws Exception {
        ConfigFiscal.carregar();
        // Termica configurada: usa a largura da bobina configurada nela (32 = 58 mm, 48 = 80 mm...)
        int col = termica.ImpressoraTermica.configurada() ? termica.ConfigTermica.carregar().colunas : ConfigFiscal.COLUNAS_CUPOM;
        ImpressoraEscPos.enviar(gerar(c, col), ConfigFiscal.IMPRESSORA_NFCE);
    }

    /** Cupom de exemplo para testar a impressora (sem valor fiscal). */
    public static CupomNfce cupomTeste() {
        CupomNfce c = new CupomNfce();
        c.ambiente = "2"; // imprime "SEM VALOR FISCAL"
        c.numero = 999999;
        c.serie = ConfigFiscal.SERIE;
        c.chave = "35000000000000000000650010009999991000000000";
        c.protocolo = "TESTE DE IMPRESSAO";
        c.cpfCnpj = "12345678909";
        c.nomeCliente = "TESTE DE IMPRESSAO";
        CupomNfce.Item it = new CupomNfce.Item();
        it.codigo = "000001";
        it.descricao = "PRODUTO DE TESTE - IMPRESSORA TERMICA 80MM ACENTUACAO: ACAO, PECA";
        it.quantidade = new BigDecimal("2");
        it.valorUnitario = new BigDecimal("5.26");
        it.valorTotal = new BigDecimal("10.52");
        c.itens.add(it);
        c.total = it.valorTotal;
        c.valorPago = new BigDecimal("20.00");
        c.troco = new BigDecimal("9.48");
        c.urlQrCode = QrCodeNfce.urlConsulta("1");
        c.idPedido = 123456;
        return c;
    }

    public static byte[] gerar(CupomNfce c, int col) {
        ImpressoraEscPos p = new ImpressoraEscPos().iniciar();
        String sep = repetir('-', col);

        // Divisao I - emitente
        p.alinhar(1).negrito(true);
        for (String l : quebrar(ConfigFiscal.NOME_EMITENTE, col)) p.linha(l);
        p.negrito(false);
        p.linha(cortar("CNPJ: " + cnpj(ConfigFiscal.CNPJ_EMITENTE) + "  IE: " + ConfigFiscal.IE_EMITENTE, col));
        String end = ConfigFiscal.ENDERECO + (ConfigFiscal.NRO.isEmpty() ? "" : ", " + ConfigFiscal.NRO)
                + (ConfigFiscal.BAIRRO.isEmpty() ? "" : " - " + ConfigFiscal.BAIRRO);
        for (String l : quebrar(end, col)) p.linha(l);
        p.linha(cortar(ConfigFiscal.MUNICIPIO + " - " + ConfigFiscal.UF
                + (ConfigFiscal.CEP.isEmpty() ? "" : "  CEP " + ConfigFiscal.CEP), col));
        p.linha(sep);

        // Divisao II - titulo
        p.negrito(true).linha("DANFE NFC-e - Documento Auxiliar").negrito(false);
        p.linha("da Nota Fiscal de Consumidor Eletronica");
        if (c.segundaVia) p.negrito(true).linha("*** SEGUNDA VIA ***").negrito(false);
        if ("2".equals(c.ambiente)) {
            p.negrito(true);
            for (String l : quebrar("EMITIDA EM AMBIENTE DE HOMOLOGACAO - SEM VALOR FISCAL", col)) p.linha(l);
            p.negrito(false);
        }
        p.linha(sep);

        // Divisao III - itens
        p.alinhar(0);
        p.linha(cortar("#   CODIGO   DESCRICAO", col));
        p.linha(direita("QTD UN x VL UNIT", "VL TOTAL", col));
        int n = 0;
        BigDecimal qtdItens = BigDecimal.ZERO;
        for (CupomNfce.Item it : c.itens) {
            n++;
            String cab = String.format("%03d %s ", n, it.codigo);
            List<String> desc = quebrar(cab + it.descricao, col);
            for (String l : desc) p.linha(l);
            p.linha(direita("   " + D3.format(it.quantidade) + " " + it.unidade + " x " + D2.format(it.valorUnitario),
                    D2.format(it.valorTotal), col));
            if (it.desconto != null && it.desconto.signum() > 0)   // 1.32.0
                p.linha(direita("   DESCONTO", "-" + D2.format(it.desconto), col));
            qtdItens = qtdItens.add(BigDecimal.ONE);
        }
        p.linha(sep);

        // Divisao IV - totais e pagamento
        p.linha(direita("QTD. TOTAL DE ITENS", String.valueOf(c.itens.size()), col));
        if (c.desconto().signum() > 0) {   // 1.32.0
            p.linha(direita("VALOR TOTAL R$", D2.format(c.totalBruto()), col));
            p.linha(direita("DESCONTO R$", "-" + D2.format(c.desconto()), col));
        }
        p.negrito(true).linha(direita("VALOR A PAGAR R$", D2.format(c.total), col)).negrito(false);
        p.linha(direita("FORMA DE PAGAMENTO", "VALOR PAGO R$", col));
        BigDecimal pago = c.valorPago == null || c.valorPago.signum() == 0 ? c.total : c.valorPago;
        p.linha(direita(nomePagamento(c.formaPagamento), D2.format(pago), col));
        if (c.troco != null && c.troco.signum() > 0) p.linha(direita("TROCO R$", D2.format(c.troco), col));
        p.linha(sep);

        // Divisao V - consulta pela chave
        p.alinhar(1);
        p.negrito(true).linha("Consulte pela Chave de Acesso em").negrito(false);
        String url = c.urlConsulta == null || c.urlConsulta.isEmpty() ? QrCodeNfce.urlConsulta(c.ambiente) : c.urlConsulta;
        for (String l : quebrar(url, col)) p.linha(l);
        for (String l : quebrar(chaveFormatada(c.chave), col)) p.linha(l);
        p.linha(sep);

        // Divisao VI - consumidor
        if (c.cpfCnpj == null || c.cpfCnpj.isEmpty()) {
            p.linha("CONSUMIDOR NAO IDENTIFICADO");
        } else {
            p.linha("CONSUMIDOR - " + (c.cpfCnpj.length() == 11 ? "CPF " + cpf(c.cpfCnpj) : "CNPJ " + cnpj(c.cpfCnpj)));
            if (c.nomeCliente != null && !c.nomeCliente.trim().isEmpty()) p.linha(cortar(c.nomeCliente.trim(), col));
        }
        p.linha(sep);

        // Divisao VII - identificacao e protocolo
        p.negrito(true).linha(cortar("NFC-e n " + c.numero + "  Serie " + c.serie + "  "
                + c.dataEmissao.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")), col)).negrito(false);
        if (c.protocolo != null && !c.protocolo.isEmpty()) p.linha("Protocolo de autorizacao: " + c.protocolo);
        if (c.dataAutorizacao != null && !c.dataAutorizacao.isEmpty()) p.linha("Data de autorizacao: " + dataSefaz(c.dataAutorizacao));

        // Divisao V (QR Code)
        if (c.urlQrCode != null && !c.urlQrCode.isEmpty()) {
            p.texto("\n").qrCode(c.urlQrCode, 5).texto("\n");
        } else {
            p.linha("(QR Code indisponivel - consulte pela chave acima)");
        }

        // Tributos (Lei 12.741/2012)
        if (c.tributos != null && !c.tributos.isEmpty()) {
            for (String l : quebrar("Tributos Totais Incidentes (Lei Federal 12.741/2012): R$ " + c.tributos, col)) p.linha(l);
        }

        // Pedido em codigo de barras
        if (c.idPedido > 0) {
            p.linha(sep);
            p.negrito(true).linha("PEDIDO: " + c.idPedido).negrito(false);
            p.code128(String.valueOf(c.idPedido));
        }

        p.alinhar(0).avancar(4).cortar();
        return p.bytes();
    }

    // ------------------------------------------------------------------ utilitarios

    private static String nomePagamento(String f) {
        if (f == null) return "Dinheiro";
        switch (f.trim().toUpperCase()) {
            case "PIX": return "PIX";
            case "CARTAO DEBITO": return "Cartao de Debito";
            case "CARTAO CREDITO": return "Cartao de Credito";
            case "CREDIARIO": return "Credito Loja";
            default: return "Dinheiro";
        }
    }

    static String direita(String esq, String dir, int col) {
        int espaco = col - dir.length();
        if (esq.length() >= espaco) esq = esq.substring(0, Math.max(0, espaco - 1));
        return esq + repetir(' ', col - esq.length() - dir.length()) + dir;
    }

    static List<String> quebrar(String s, int col) {
        List<String> linhas = new ArrayList<>();
        if (s == null || s.trim().isEmpty()) return linhas;
        StringBuilder atual = new StringBuilder();
        for (String palavra : s.trim().split("\\s+")) {
            while (palavra.length() > col) { // palavra maior que a linha (ex.: URL)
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
        return linhas;
    }

    private static String cortar(String s, int col) { return s.length() <= col ? s : s.substring(0, col); }

    private static String repetir(char c, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(c);
        return b.toString();
    }

    private static String chaveFormatada(String chave) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < chave.length(); i += 4) b.append(chave, i, Math.min(i + 4, chave.length())).append(' ');
        return b.toString().trim();
    }

    private static String cnpj(String s) {
        return s != null && s.length() == 14 ? s.substring(0, 2) + "." + s.substring(2, 5) + "." + s.substring(5, 8) + "/"
                + s.substring(8, 12) + "-" + s.substring(12) : s;
    }

    /** CPF parcialmente oculto no cupom (seguranca): XXX.169.038-XX. O XML guarda o CPF completo. */
    private static String cpf(String s) {
        return s.length() == 11 ? "XXX." + s.substring(3, 6) + "." + s.substring(6, 9) + "-XX" : s;
    }

    /** "2026-09-24T12:00:00-03:00" -> "24/09/2026 12:00:00" */
    private static String dataSefaz(String d) {
        if (d.length() >= 19 && d.charAt(4) == '-') {
            return d.substring(8, 10) + "/" + d.substring(5, 7) + "/" + d.substring(0, 4) + " " + d.substring(11, 19);
        }
        return d;
    }

    static BigDecimal arred(BigDecimal v) { return v == null ? BigDecimal.ZERO : v.setScale(2, RoundingMode.HALF_UP); }
}
