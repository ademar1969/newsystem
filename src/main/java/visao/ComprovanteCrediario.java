package visao;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.print.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * COMPROVANTE DE VENDA NO CREDIÁRIO.
 *
 * Sai automaticamente quando a venda é finalizada no crediário (F7) e pode ser
 * reimpresso pelo botão "Crediário" de Pedidos Finalizados.
 * Tem: dados da loja, pedido, cliente, itens, valor, termo de reconhecimento do débito,
 * linha para a ASSINATURA DA PESSOA AUTORIZADA, NOME e RG (preenchidos à mão) e,
 * no final, o CÓDIGO DE BARRAS (Code 128) com o número do pedido. Esse código é lido
 * depois no Faturamento (campo "Pedido") para emitir a nota fiscal.
 *
 * A quantidade de vias é escolhida na hora (só neste comprovante) e a impressão sai direto:
 * na térmica configurada ou, sem térmica, na impressora padrão do Windows.
 * O padrão vem de fiscal.properties:  crediario.vias=1
 */
public class ComprovanteCrediario {

    private static final int MAX_VIAS = 10;

    /** true se o pedido foi lançado no crediário (venda normal ou diferença de troca). */
    public static boolean ehCrediario(Map<String, Object> cab) {
        Object eh = cab.get("eh_crediario");
        if (eh instanceof Boolean && (Boolean) eh) return true;
        if (eh instanceof Number && ((Number) eh).intValue() == 1) return true;
        return texto(cab.get("forma_pagamento")).toUpperCase().contains("CREDI");
    }

    /** true se o pedido gravado foi lançado no crediário. */
    public static boolean pedidoEhCrediario(long idVenda) {
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        return !cab.isEmpty() && ehCrediario(cab);
    }

    /**
     * Pergunta só a QUANTIDADE DE VIAS e imprime DIRETO:
     * na térmica configurada (ESC/POS) ou, sem térmica, na impressora padrão do Windows.
     * Enter = imprimir. ESC = não imprimir.
     */
    public static void emitir(Component parent, long idVenda) {
        emitir(parent, idVenda, false);
    }

    /** @param vendaNoCrediario true quando o PDV acabou de gravar a venda no crediário (não confere de novo). */
    public static void emitir(Component parent, long idVenda, boolean vendaNoCrediario) {
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        if (cab.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Pedido " + idVenda + " não encontrado.", "Comprovante de Crediário",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!vendaNoCrediario && !ehCrediario(cab)) {
            JOptionPane.showMessageDialog(parent, "O pedido " + idVenda + " não foi lançado no crediário.\n"
                            + "O comprovante com assinatura é só para vendas no CREDIÁRIO.",
                    "Comprovante de Crediário", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<Object[]> itens = VendaFinalizadaDAO.buscarItens(idVenda);

        boolean usaTermica = termica.ImpressoraTermica.configurada();
        String destino;
        if (usaTermica) {
            destino = "Térmica: " + termica.ImpressoraTermica.config();
        } else {
            javax.print.PrintService padrao = javax.print.PrintServiceLookup.lookupDefaultPrintService();
            destino = "Impressora padrão do Windows: " + (padrao == null ? "(nenhuma)" : padrao.getName());
        }

        // ---- Quantidade de vias (só no crediário) ----
        int padraoVias = Math.max(1, Math.min(MAX_VIAS, inteiro(ConfiguracaoFiscal.get("crediario.vias", "1"), 1)));
        JSpinner spVias = new JSpinner(new SpinnerNumberModel(padraoVias, 1, MAX_VIAS, 1));
        spVias.setFont(spVias.getFont().deriveFont(Font.BOLD, 22f));
        JFormattedTextField campo = ((JSpinner.DefaultEditor) spVias.getEditor()).getTextField();
        campo.setColumns(3);
        campo.setHorizontalAlignment(JTextField.CENTER);

        JLabel titulo = new JLabel("<html><b>COMPROVANTE DO CREDIÁRIO - PEDIDO " + idVenda + "</b><br>"
                + "Assinatura da pessoa autorizada, RG e código de barras do pedido.</html>");
        JLabel lblVias = new JLabel("Quantidade de vias:");
        lblVias.setFont(lblVias.getFont().deriveFont(Font.BOLD, 16f));
        JLabel lblDestino = new JLabel(destino);
        lblDestino.setFont(lblDestino.getFont().deriveFont(Font.PLAIN, 11f));

        JPanel pVias = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        pVias.add(lblVias);
        pVias.add(spVias);
        JPanel conteudo = new JPanel(new BorderLayout(0, 6));
        conteudo.add(titulo, BorderLayout.NORTH);
        conteudo.add(pVias, BorderLayout.CENTER);
        conteudo.add(lblDestino, BorderLayout.SOUTH);

        Object[] opcoes = {"Imprimir (Enter)", "Não imprimir (Esc)"};
        JOptionPane op = new JOptionPane(conteudo, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION, null,
                opcoes, opcoes[0]);
        JDialog d = op.createDialog(parent, "Comprovante de Crediário");
        // Enter no campo de vias = imprimir
        campo.addActionListener(e -> {
            try { spVias.commitEdit(); } catch (java.text.ParseException ignore) { }
            op.setValue(opcoes[0]);
        });
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) {
                SwingUtilities.invokeLater(() -> { campo.requestFocusInWindow(); campo.selectAll(); });
            }
        });
        d.setVisible(true);
        d.dispose();

        if (!opcoes[0].equals(op.getValue())) return;
        try { spVias.commitEdit(); } catch (java.text.ParseException ignore) { }
        int vias = Math.max(1, Math.min(MAX_VIAS, ((Number) spVias.getValue()).intValue()));

        if (usaTermica) {
            imprimirTermica(parent, idVenda, cab, itens, vias);
        } else {
            imprimirWindows(parent, idVenda, cab, itens, vias);
        }
    }

    // ------------------------------------------------------------------
    // Texto do comprovante (sem o código de barras, que vai no final)
    // ------------------------------------------------------------------
    static List<String> montarLinhas(long idVenda, Map<String, Object> cab, List<Object[]> itens,
                                     int col, int via, int totalVias) {
        List<String> l = new ArrayList<>();
        String traco = repetir('-', col);

        ImpressaoPedido.adicionarCabecalhoEmpresa(l, col);
        l.add(traco);
        l.add(centro("COMPROVANTE DE VENDA NO CREDIARIO", col));
        l.add(centro("PEDIDO N. " + idVenda, col));
        if (totalVias > 1) l.add(centro("VIA " + via + " DE " + totalVias, col));
        l.add(centro("DOCUMENTO SEM VALOR FISCAL", col));
        if (texto(cab.get("status")).toUpperCase().contains("CANCEL")) {
            l.add(centro("*** PEDIDO CANCELADO ***", col));
        }
        l.add(traco);

        Object data = cab.get("data_venda");
        String dataTxt = (data instanceof java.util.Date)
                ? new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format((java.util.Date) data)
                : texto(data);
        l.add("Data: " + dataTxt);
        l.addAll(quebrar("Cliente: " + texto(cab.get("id_cliente")) + " - " + texto(cab.get("nome_cliente")), col));
        l.add("Vendedor: " + texto(cab.get("usuario")));
        l.add(traco);

        l.add("ITEM CODIGO DESCRICAO");
        l.add(direita("QTD x VL.UNIT     VL.TOTAL", col));
        l.add(traco);
        double soma = 0;
        int n = 1;
        for (Object[] it : itens) {
            l.addAll(quebrar(String.format("%03d %s %s", n++, it[0], it[1]), col));
            // 1.31.4: brinde / bonificado / troca / consignado na linha abaixo do item
            if (it.length > 5 && it[5] != null && !it[5].toString().isEmpty()) l.addAll(quebrar("    " + it[5], col));
            double qtd = num(it[2]), unit = num(it[3]), tot = num(it[4]);
            l.add(direita(String.format("%s x %s   %s", fmtQtd(qtd), moeda(unit), moeda(tot)), col));
            soma += tot;
        }
        l.add(traco);

        double total = cab.get("valor_total") instanceof Number ? ((Number) cab.get("valor_total")).doubleValue() : soma;
        double divida = total;
        l.add(duasColunas("QTD. TOTAL DE ITENS", String.valueOf(itens.size()), col));
        l.add(duasColunas("VALOR TOTAL R$", moeda(total), col));
        if (devolucao.TrocaCheckout.ehTroca(texto(cab.get("forma_pagamento")))) {
            double cred = devolucao.DevolucaoRepository.creditoUsadoNaVenda(idVenda).doubleValue();
            divida = Math.max(0, total - cred);
            l.add(duasColunas("(-) CREDITO DE TROCA R$", moeda(cred), col));
        }
        l.add(duasColunas("VALOR NO CREDIARIO R$", moeda(divida), col));
        l.add(traco);

        l.addAll(quebrar("Reconheco a compra dos produtos acima e o debito de R$ " + moeda(divida)
                + " lancado no crediario do cliente " + texto(cab.get("nome_cliente")).trim()
                + ", a ser pago conforme combinado com a loja.", col));
        l.add("");
        l.add("");
        l.add("");
        l.add(repetir('_', col));
        l.add(centro("ASSINATURA DA PESSOA AUTORIZADA", col));
        l.add("");
        l.add("");
        l.add(sublinhar("NOME: ", col));
        l.add("");
        l.add("");
        l.add(sublinhar("RG: ", col));
        l.add("");
        l.add(traco);
        l.add(centro("PEDIDO PARA EMISSAO DA NOTA FISCAL", col));
        return l;
    }

    // ------------------------------------------------------------------
    // Impressora térmica (ESC/POS): texto + código de barras como imagem
    // ------------------------------------------------------------------
    private static void imprimirTermica(Component parent, long idVenda, Map<String, Object> cab,
                                        List<Object[]> itens, int vias) {
        if (!termica.ImpressoraTermica.configurada()) {
            int op = JOptionPane.showConfirmDialog(parent, "A impressora térmica ainda não foi configurada neste computador.\n"
                    + "Configurar agora?", "Comprovante de Crediário", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (op != JOptionPane.YES_OPTION) return;
            termica.TelaConfiguracaoTermica.abrir(parent);
            if (!termica.ImpressoraTermica.configurada()) return;
        }
        termica.ConfigTermica c = termica.ImpressoraTermica.config();
        int col = Math.max(16, c.colunas);
        int larguraPontos = col <= 32 ? 384 : 576;   // 58 mm = 384 pontos | 80 mm = 576 pontos
        String codigo = String.valueOf(idVenda);

        termica.EscPos p = new termica.EscPos(c.charset);
        for (int v = 1; v <= vias; v++) {
            p.inicializar().codePage(c.codePage).fonteB(c.fonteB);
            for (String linha : montarLinhas(idVenda, cab, itens, col, v, vias)) p.linha(linha);
            p.linha();
            p.linha();
            p.alinhar(1);
            if ("IMAGEM".equalsIgnoreCase(c.qrModo)) {
                p.imagem(matrizBarras(codigo), larguraPontos, 100);
            } else {
                p.code128(codigo, col <= 32 ? 2 : 3, 100);
            }
            p.linha();
            p.negrito(true).tamanho(2, 2).linha(codigo).tamanho(1, 1).negrito(false);
            p.alinhar(0);
            p.avancar(4).cortar(c.corte);
        }

        Cursor antes = parent == null ? null : parent.getCursor();
        try {
            if (parent != null) parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            termica.ImpressoraTermica.enviar(c, p.bytes());
        } catch (Exception e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(parent, "Não foi possível imprimir o comprovante na térmica.\n\n"
                    + e.getMessage() + "\n\nImpressora: " + c, "Comprovante de Crediário", JOptionPane.ERROR_MESSAGE);
        } finally {
            if (parent != null) parent.setCursor(antes);
        }
    }

    // ------------------------------------------------------------------
    // Impressora do Windows: uma via por página
    // ------------------------------------------------------------------
    private static void imprimirWindows(Component parent, long idVenda, Map<String, Object> cab,
                                        List<Object[]> itens, int vias) {
        int col = colunasWindows();
        List<List<String>> paginas = new ArrayList<>();
        for (int v = 1; v <= vias; v++) paginas.add(montarLinhas(idVenda, cab, itens, col, v, vias));
        int tamanhoFonte = inteiro(ConfiguracaoFiscal.get("impressao.fonte_tamanho", "8"), 8);

        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Comprovante Crediario " + idVenda);
        job.setPrintable(new PrintableComprovante(paginas, String.valueOf(idVenda),
                new Font(Font.MONOSPACED, Font.PLAIN, tamanhoFonte)));
        // Direto na impressora padrão; só abre a escolha se o Windows não tiver impressora padrão
        if (job.getPrintService() == null && !job.printDialog()) return;
        try {
            job.print();
        } catch (PrinterException e) {
            JOptionPane.showMessageDialog(parent, "Erro ao imprimir: " + e.getMessage(), "Comprovante de Crediário",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private static class PrintableComprovante implements Printable {
        private final List<List<String>> paginas;
        private final String codigo;
        private final Font fonte;

        PrintableComprovante(List<List<String>> paginas, String codigo, Font fonte) {
            this.paginas = paginas;
            this.codigo = codigo;
            this.fonte = fonte;
        }

        @Override
        public int print(Graphics g, PageFormat pf, int pagina) {
            if (pagina >= paginas.size()) return NO_SUCH_PAGE;
            List<String> linhas = paginas.get(pagina);
            Graphics2D g2 = (Graphics2D) g;
            g2.setColor(Color.BLACK);
            g2.setFont(fonte);
            FontMetrics fm = g2.getFontMetrics();

            BufferedImage img = imagemBarras(codigo, 1, 40);
            Font fonteNumero = fonte.deriveFont(Font.BOLD, fonte.getSize2D() + 4f);
            int alturaNumero = g2.getFontMetrics(fonteNumero).getHeight();

            // Largura do texto e altura total da via
            int largTexto = 0;
            for (String s : linhas) largTexto = Math.max(largTexto, fm.stringWidth(s));
            double largura = Math.max(largTexto, img.getWidth());
            double altura = linhas.size() * fm.getHeight() + 8 + img.getHeight() + alturaNumero;

            // Se não couber na página, reduz tudo proporcionalmente (a via fica numa página só)
            double escala = Math.min(1.0, Math.min(pf.getImageableWidth() / largura, pf.getImageableHeight() / altura));
            g2.translate(pf.getImageableX(), pf.getImageableY());
            g2.scale(escala, escala);

            int y = fm.getAscent();
            for (String s : linhas) {
                g2.drawString(s, 0, y);
                y += fm.getHeight();
            }
            y += 8 - fm.getAscent();
            int centroX = (int) (Math.min(largTexto, pf.getImageableWidth() / escala) / 2);
            g2.drawImage(img, Math.max(0, centroX - img.getWidth() / 2), y, null);
            y += img.getHeight();
            g2.setFont(fonteNumero);
            FontMetrics fn = g2.getFontMetrics();
            g2.drawString(codigo, Math.max(0, centroX - fn.stringWidth(codigo) / 2), y + fn.getAscent());
            return PAGE_EXISTS;
        }
    }

    // ------------------------------------------------------------------
    // Código de barras Code 128 (o mesmo lido pelo campo "Pedido" do Faturamento)
    // ------------------------------------------------------------------
    static BitMatrix matrizBarras(String codigo) {
        // altura 1: só a sequência de barras; a altura é dada na impressão
        return new Code128Writer().encode(codigo, BarcodeFormat.CODE_128, 0, 1);
    }

    /** Imagem do código de barras com {@code modulo} pixels por barra fina e a altura dada. */
    static BufferedImage imagemBarras(String codigo, int modulo, int altura) {
        BitMatrix m = matrizBarras(codigo);
        int quiet = 10 * modulo;
        int w = m.getWidth() * modulo + 2 * quiet;
        BufferedImage img = new BufferedImage(w, altura, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, altura);
        g.setColor(Color.BLACK);
        for (int x = 0; x < m.getWidth(); x++) {
            if (m.get(x, 0)) g.fillRect(quiet + x * modulo, 0, modulo, altura);
        }
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------
    // Utilitários
    // ------------------------------------------------------------------
    private static int colunasWindows() {
        return inteiro(ConfiguracaoFiscal.get("impressao.colunas", "48"), 48);
    }

    private static String texto(Object o) { return o == null ? "" : o.toString(); }

    private static int inteiro(String s, int padrao) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return padrao; }
    }

    private static double num(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(texto(o).replace(",", ".")); } catch (Exception e) { return 0; }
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

    private static String sublinhar(String rotulo, int col) {
        return rotulo + repetir('_', Math.max(4, col - rotulo.length()));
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
}
