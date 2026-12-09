package entrada;

import java.io.File;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Le o PDF do DANFE (NF-e) extraindo o texto com o Apache PDFBox.
 *
 * O PDFBox e carregado por reflexao: o modulo compila e roda sem ele,
 * so a leitura de PDF fica indisponivel. Funciona com PDFBox 2.x e 3.x.
 *
 * IMPORTANTE: o DANFE e uma impressao, cada emissor usa um layout. A leitura e
 * "melhor esforco" e os itens devem ser conferidos na grid. Sempre que possivel use o XML.
 */
public class LeitorPdfDanfe {

    // CODIGO  DESCRICAO  NCM  CST  CFOP  UN  QTD  V.UNIT  V.TOTAL ...
    private static final Pattern ITEM = Pattern.compile(
            "^\\s*(\\S+)\\s+(.+?)\\s+(\\d{8})\\s+(\\d{3,4})\\s+([1-7]\\d{3})\\s+([A-Za-z]{1,6}\\d?)\\s+"
                    + "(\\d{1,3}(?:\\.\\d{3})*,\\d+)\\s+(\\d{1,3}(?:\\.\\d{3})*,\\d+)\\s+(\\d{1,3}(?:\\.\\d{3})*,\\d+)");
    private static final Pattern CHAVE = Pattern.compile("((?:\\d{4}\\s?){10}\\d{4})");
    private static final Pattern DATA = Pattern.compile("(\\d{2})/(\\d{2})/(\\d{4})");

    public static boolean pdfboxDisponivel() {
        try {
            Class.forName("org.apache.pdfbox.text.PDFTextStripper");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    public NotaEntrada ler(File arquivo) throws Exception {
        if (!pdfboxDisponivel()) {
            throw new Exception("Para ler PDF adicione o Apache PDFBox ao projeto (pdfbox-app-3.x.jar).\n"
                    + "Enquanto isso, use o XML da nota.");
        }
        String texto = extrairTexto(arquivo);
        if (texto.trim().length() < 50) {
            throw new Exception("O PDF nao tem texto (provavelmente e uma imagem escaneada). Use o XML da nota.");
        }

        NotaEntrada n = new NotaEntrada();
        n.origem = "PDF";
        n.avisos.add("Nota lida do PDF: confira TODOS os itens, quantidades e valores antes de incluir.");
        n.avisos.add("No PDF nao ha EAN nem rateio de frete/IPI/ST por item: o custo usa so o valor do produto.");

        // Chave -> CNPJ do emitente, modelo, serie e numero (sempre corretos, vem da propria chave)
        Matcher mc = CHAVE.matcher(texto);
        while (mc.find()) {
            String c = mc.group(1).replaceAll("\\s", "");
            if (c.length() == 44 && (c.substring(20, 22).equals("55") || c.substring(20, 22).equals("65"))) {
                n.chave = c;
                break;
            }
        }
        if (n.chave.length() == 44) {
            n.cnpjFornecedor = n.chave.substring(6, 20);
            n.modelo = n.chave.substring(20, 22);
            n.serie = String.valueOf(Integer.parseInt(n.chave.substring(22, 25)));
            n.numero = String.valueOf(Integer.parseInt(n.chave.substring(25, 34)));
        } else {
            n.avisos.add("Chave de acesso nao encontrada no PDF. Informe o numero da nota manualmente.");
        }

        String maiusculo = texto.toUpperCase();
        Matcher mr = Pattern.compile("RECEBEMOS DE\\s+(.+?)\\s+OS PRODUTOS", Pattern.DOTALL).matcher(maiusculo);
        if (mr.find()) n.nomeFornecedor = mr.group(1).replaceAll("\\s+", " ").trim();

        int posEmissao = maiusculo.indexOf("EMISS");
        Matcher md = DATA.matcher(texto);
        if (md.find(Math.max(0, posEmissao))) {
            n.dataEmissao = md.group(3) + "-" + md.group(2) + "-" + md.group(1);
        }

        // Itens: somente dentro do quadro de produtos
        String[] linhas = texto.split("\\r?\\n");
        boolean noQuadro = false;
        ItemEntrada ultimo = null;
        int seq = 0;
        for (String linha : linhas) {
            String up = linha.toUpperCase();
            if (up.contains("DADOS DO PRODUTO") || up.contains("DADOS DOS PRODUTOS")) { noQuadro = true; continue; }
            if (!noQuadro) {
                // alguns DANFEs nao tem o titulo: comeca no primeiro item reconhecido
                if (ITEM.matcher(linha).find()) noQuadro = true; else continue;
            }
            if (up.contains("DADOS ADICIONAIS") || up.contains("CALCULO DO ISSQN") || up.contains("CÁLCULO DO ISSQN")) break;

            Matcher m = ITEM.matcher(linha);
            if (m.find()) {
                ItemEntrada it = new ItemEntrada();
                it.numeroItem = ++seq;
                it.codigoFornecedor = m.group(1);
                it.descricao = m.group(2).trim();
                it.ncm = m.group(3);
                it.cfop = m.group(5);
                it.unidade = m.group(6).toUpperCase();
                it.quantidade = br(m.group(7));
                it.valorUnitario = br(m.group(8));
                it.valorTotal = br(m.group(9));
                n.itens.add(it);
                ultimo = it;
            } else if (ultimo != null && continuacaoDeDescricao(linha)) {
                ultimo.descricao = (ultimo.descricao + " " + linha.trim()).trim();
            }
        }

        for (ItemEntrada it : n.itens) n.valorProdutos = n.valorProdutos.add(it.valorTotal);
        n.valorTotal = n.valorProdutos;
        if (n.itens.isEmpty()) {
            n.avisos.add("Nao foi possivel reconhecer os itens neste layout de DANFE. Use o XML da nota.");
        }
        return n;
    }

    /** Linha curta, sem valores monetarios e sem cabecalho: provavelmente resto da descricao. */
    private static boolean continuacaoDeDescricao(String linha) {
        String t = linha.trim();
        if (t.isEmpty() || t.length() > 60) return false;
        if (t.matches(".*\\d+,\\d{2}.*")) return false;
        String up = t.toUpperCase();
        return !(up.contains("CÓDIGO") || up.contains("CODIGO") || up.contains("DESCRI") || up.contains("NCM")
                || up.contains("CFOP") || up.contains("VALOR") || up.contains("FOLHA"));
    }

    private static String extrairTexto(File arquivo) throws Exception {
        Object documento = null;
        try {
            try { // PDFBox 3.x
                Class<?> loader = Class.forName("org.apache.pdfbox.Loader");
                documento = loader.getMethod("loadPDF", File.class).invoke(null, arquivo);
            } catch (ClassNotFoundException e) { // PDFBox 2.x
                Class<?> pd = Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
                documento = pd.getMethod("load", File.class).invoke(null, arquivo);
            }
            Class<?> pdDoc = Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
            Class<?> stripperCls = Class.forName("org.apache.pdfbox.text.PDFTextStripper");
            Object stripper = stripperCls.getConstructor().newInstance();
            stripperCls.getMethod("setSortByPosition", boolean.class).invoke(stripper, true);
            Method getText = stripperCls.getMethod("getText", pdDoc);
            return (String) getText.invoke(stripper, documento);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw new Exception("Erro ao ler o PDF: " + e.getCause().getMessage(), e.getCause());
        } finally {
            if (documento != null) {
                try { documento.getClass().getMethod("close").invoke(documento); } catch (Exception ignored) { }
            }
        }
    }

    /** "1.234,5600" -> 1234.5600 */
    private static BigDecimal br(String s) {
        return LeitorXmlNFe.dec(s.replace(".", "").replace(",", "."));
    }
}
