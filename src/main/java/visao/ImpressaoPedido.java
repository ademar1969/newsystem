package visao;

import javax.swing.*;
import java.awt.*;
import java.awt.print.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Impressão do PEDIDO (documento sem valor fiscal) com itens, totais,
 * forma de pagamento e valor aproximado dos tributos (Lei 12.741/2012).
 * Mostra uma prévia e imprime na impressora escolhida (térmica 80mm, 58mm ou A4).
 */
public class ImpressaoPedido {

    /**
     * "So pedido" do fechamento: manda o pedido DIRETO para a impressora termica, sem previa.
     * Crediario sai como o comprovante (assinatura, RG e codigo de barras). Se a termica falhar
     * ou nao estiver configurada, abre a previa de sempre para imprimir de outro jeito.
     */
    public static void imprimirNaTermica(Component parent, long idVenda) {
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        if (cab.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Pedido " + idVenda + " não encontrado.", "Impressão", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (ComprovanteCrediario.ehCrediario(cab)) {
            ComprovanteCrediario.emitir(parent, idVenda, true);
            return;
        }
        List<String> linhas = montarLinhas(idVenda, cab, VendaFinalizadaDAO.buscarItens(idVenda));
        if (!termica.ImpressoraTermica.imprimirLinhas(parent, linhas, "Pedido " + idVenda)) {
            visualizarEImprimir(parent, idVenda);
        }
    }

    public static void visualizarEImprimir(Component parent, long idVenda) {
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        if (cab.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Pedido " + idVenda + " não encontrado.", "Impressão", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // Venda no CREDIÁRIO: o pedido sai como o comprovante com assinatura, RG e código de barras
        if (ComprovanteCrediario.ehCrediario(cab)) {
            ComprovanteCrediario.emitir(parent, idVenda);
            return;
        }
        List<Object[]> itens = VendaFinalizadaDAO.buscarItens(idVenda);
        List<String> linhas = montarLinhas(idVenda, cab, itens);

        int tamanhoFonte = Integer.parseInt(ConfiguracaoFiscal.get("impressao.fonte_tamanho", "8"));
        Font fonte = new Font(Font.MONOSPACED, Font.PLAIN, tamanhoFonte);

        // ---- Prévia ----
        JTextArea area = new JTextArea(String.join("\n", linhas));
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        area.setEditable(false);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(520, 560));

        Object[] opcoes = {"Imprimir", "Térmica direta", "Fechar"};
        int r = JOptionPane.showOptionDialog(parent, scroll, "Pedido " + idVenda + " - Prévia de Impressão",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, opcoes, opcoes[0]);
        if (r == 1) {
            // Direto na impressora térmica (ESC/POS), sem o diálogo do Windows
            termica.ImpressoraTermica.imprimirLinhas(parent, linhas, "Pedido " + idVenda);
            return;
        }
        if (r != 0) return;

        // ---- Impressão ----
        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Pedido " + idVenda);
        job.setPrintable(new PrintableLinhas(linhas, fonte));
        if (job.printDialog()) {
            try {
                job.print();
            } catch (PrinterException e) {
                JOptionPane.showMessageDialog(parent, "Erro ao imprimir: " + e.getMessage(), "Impressão", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // ------------------------------------------------------------------
    // Montagem do texto
    // ------------------------------------------------------------------
    static List<String> montarLinhas(long idVenda, Map<String, Object> cab, List<Object[]> itens) {
        int col = Integer.parseInt(ConfiguracaoFiscal.get("impressao.colunas", "48"));
        List<String> l = new ArrayList<>();
        String traco = repetir('-', col);

        adicionarCabecalhoEmpresa(l, col);
        l.add(traco);
        l.add(centro("PEDIDO DE VENDA N. " + idVenda, col));
        l.add(centro("DOCUMENTO SEM VALOR FISCAL", col));
        if (texto(cab.get("status")).toUpperCase().contains("CANCEL")) {
            l.add(traco);
            l.add(centro("*** PEDIDO CANCELADO ***", col));
            l.add(centro("SEM VALIDADE - ITENS DEVOLVIDOS AO ESTOQUE", col));
        }
        boolean troca = devolucao.TrocaCheckout.ehTroca(texto(cab.get("forma_pagamento")));
        if (troca) {
            l.add(traco);
            l.add(centro("*** PRODUTO EM TROCA ***", col));
            l.add(centro("SEM EFEITO FISCAL - IMPOSTO JA RECOLHIDO", col));
            l.add(centro("NA VENDA ORIGINAL", col));
        }
        l.add(traco);

        Object data = cab.get("data_venda");
        String dataTxt = (data instanceof java.util.Date)
                ? new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format((java.util.Date) data)
                : String.valueOf(data);
        l.add("Data: " + dataTxt);
        for (String s : quebrar("Cliente: " + texto(cab.get("id_cliente")) + " - " + texto(cab.get("nome_cliente")), col)) l.add(s);
        l.add("Vendedor: " + texto(cab.get("usuario")));
        l.add(traco);

        l.add("ITEM CODIGO DESCRICAO");
        l.add(direita("QTD x VL.UNIT     VL.TOTAL", col));
        l.add(traco);

        double total = 0;
        int n = 1;
        for (Object[] it : itens) {
            String cabItem = String.format("%03d %s %s", n++, it[0], it[1]);
            for (String s : quebrar(cabItem, col)) l.add(s);
            // 1.31.4: brinde / bonificado / troca / consignado na linha abaixo do item
            if (it.length > 5 && it[5] != null && !it[5].toString().isEmpty())
                for (String s : quebrar("    " + it[5], col)) l.add(s);
            double qtd = (Double) it[2], unit = (Double) it[3], tot = (Double) it[4];
            l.add(direita(String.format("%s x %s   %s", fmtQtd(qtd), moeda(unit), moeda(tot)), col));
            total += tot;
        }
        l.add(traco);

        double totalCab = cab.get("valor_total") instanceof Number ? ((Number) cab.get("valor_total")).doubleValue() : total;
        l.add(duasColunas("QTD. TOTAL DE ITENS", String.valueOf(itens.size()), col));
        l.add(duasColunas("VALOR TOTAL R$", moeda(totalCab), col));
        l.add(duasColunas("FORMA DE PAGAMENTO", texto(cab.get("forma_pagamento")), col));
        if (troca) {
            double cred = devolucao.DevolucaoRepository.creditoUsadoNaVenda(idVenda).doubleValue();
            l.add(duasColunas("(-) CREDITO DE TROCA R$", moeda(cred), col));
            l.add(duasColunas("VALOR PAGO PELO CLIENTE R$", moeda(Math.max(0, totalCab - cred)), col));
            l.add(duasColunas("SALDO DE CREDITO RESTANTE R$",
                    moeda(devolucao.DevolucaoRepository.saldoCredito(
                            (int) parseDouble(texto(cab.get("id_cliente")))).doubleValue()), col));
        }
        l.add(traco);

        // Informação fiscal: valor aproximado dos tributos (não se aplica à troca: sem efeito fiscal)
        double perc = parseDouble(ConfiguracaoFiscal.get("tributos.percentual_aproximado", "0"));
        if (perc > 0 && !troca) {
            double trib = totalCab * perc / 100.0;
            for (String s : quebrar(String.format("Valor aprox. dos tributos: R$ %s (%s%%) Fonte: %s",
                    moeda(trib), String.format("%.2f", perc), ConfiguracaoFiscal.get("tributos.fonte", "IBPT")), col)) {
                l.add(s);
            }
            l.add(traco);
        }

        l.add(centro("Obrigado pela preferencia!", col));
        l.add("");
        l.add("");
        return l;
    }

    /** Cabeçalho com os dados da tabela "empresa" (ou do fiscal.properties, se a tabela estiver vazia). */
    static void adicionarCabecalhoEmpresa(List<String> l, int col) {
        Map<String, Object> emp = VendaFinalizadaDAO.buscarEmpresa();

        if (emp.isEmpty()) {
            l.add(centro(ConfiguracaoFiscal.get("empresa.nome", ""), col));
            l.add(centro("CNPJ: " + ConfiguracaoFiscal.get("empresa.cnpj", ""), col));
            for (String s : quebrar(ConfiguracaoFiscal.get("empresa.endereco", ""), col)) l.add(centro(s, col));
            return;
        }

        String fantasia = texto(emp.get("nome_fantasia"));
        String razao = texto(emp.get("razao_social"));
        String filial = texto(emp.get("nome_filial"));
        String codFilial = texto(emp.get("codigo_filial"));
        String cnpj = texto(emp.get("cnpj"));
        String ie = texto(emp.get("inscricao_estadual"));
        String logradouro = texto(emp.get("logradouro"));
        if (logradouro.isEmpty()) logradouro = texto(emp.get("endereco"));
        String bairro = texto(emp.get("bairro"));
        String cep = texto(emp.get("cep"));
        String uf = texto(emp.get("uf"));
        String email = texto(emp.get("email"));

        for (String s : quebrar(fantasia, col)) l.add(centro(s, col));
        if (!razao.isEmpty() && !razao.equalsIgnoreCase(fantasia)) {
            for (String s : quebrar(razao, col)) l.add(centro(s, col));
        }
        if (!filial.isEmpty()) {
            l.add(centro("Filial " + (codFilial.isEmpty() ? "" : codFilial + " - ") + filial, col));
        }
        String docs = "CNPJ: " + cnpj + (ie.isEmpty() ? "" : "  IE: " + ie);
        for (String s : quebrar(docs, col)) l.add(centro(s, col));

        String endereco = logradouro + (bairro.isEmpty() ? "" : " - " + bairro);
        if (!endereco.trim().isEmpty()) {
            for (String s : quebrar(endereco, col)) l.add(centro(s, col));
        }
        String cepUf = (cep.isEmpty() ? "" : "CEP " + cep) + (uf.isEmpty() ? "" : (cep.isEmpty() ? "" : " - ") + uf);
        if (!cepUf.isEmpty()) l.add(centro(cepUf, col));
        if (!email.isEmpty()) l.add(centro(email, col));
    }

    // ------------------------------------------------------------------
    // Utilitários de texto
    // ------------------------------------------------------------------
    private static String texto(Object o) { return o == null ? "" : o.toString(); }

    private static double parseDouble(String s) {
        try { return Double.parseDouble(s.replace(",", ".")); } catch (Exception e) { return 0; }
    }

    private static String moeda(double v) { return String.format("%,.2f", v); }

    private static String fmtQtd(double q) {
        return (q == Math.rint(q)) ? String.valueOf((long) q) : String.format("%.3f", q);
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String centro(String s, int col) {
        if (s.length() >= col) return s.substring(0, col);
        return repetir(' ', (col - s.length()) / 2) + s;
    }

    private static String direita(String s, int col) {
        if (s.length() >= col) return s.substring(0, col);
        return repetir(' ', col - s.length()) + s;
    }

    private static String duasColunas(String esq, String dir, int col) {
        int espaco = col - esq.length() - dir.length();
        if (espaco < 1) return (esq + " " + dir).substring(0, Math.min(col, esq.length() + 1 + dir.length()));
        return esq + repetir(' ', espaco) + dir;
    }

    private static List<String> quebrar(String s, int col) {
        List<String> r = new ArrayList<>();
        while (s.length() > col) {
            int corte = s.lastIndexOf(' ', col);
            if (corte <= 0) corte = col;
            r.add(s.substring(0, corte));
            s = s.substring(corte).trim();
        }
        r.add(s);
        return r;
    }

    // ------------------------------------------------------------------
    // Impressão das linhas (várias páginas se necessário)
    // ------------------------------------------------------------------
    private static class PrintableLinhas implements Printable {
        private final List<String> linhas;
        private final Font fonte;

        PrintableLinhas(List<String> linhas, Font fonte) {
            this.linhas = linhas;
            this.fonte = fonte;
        }

        @Override
        public int print(Graphics g, PageFormat pf, int pagina) {
            Graphics2D g2 = (Graphics2D) g;
            g2.setFont(fonte);
            g2.setColor(Color.BLACK);
            FontMetrics fm = g2.getFontMetrics();
            int alturaLinha = fm.getHeight();
            int linhasPorPagina = Math.max(1, (int) (pf.getImageableHeight() / alturaLinha));

            int inicio = pagina * linhasPorPagina;
            if (inicio >= linhas.size()) return NO_SUCH_PAGE;

            int x = (int) pf.getImageableX();
            int y = (int) pf.getImageableY() + fm.getAscent();
            for (int i = inicio; i < Math.min(linhas.size(), inicio + linhasPorPagina); i++) {
                g2.drawString(linhas.get(i), x, y);
                y += alturaLinha;
            }
            return PAGE_EXISTS;
        }
    }
}
