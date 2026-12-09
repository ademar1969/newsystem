package manufatura.compra;

import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Copiado do VendasNFe (1.34.0 - Manufatura: entrada de insumo por XML, PDF ou cupom).
 *
 *
 * Le o documento de compra:
 *  - XML da NF-e (modelo 55) ou NFC-e (65): leitura exata (emitente, itens, pagamento, duplicatas);
 *  - PDF do DANFE ou do cupom NFC-e: extrai o texto e reconhece chave de acesso, emitente, data, itens
 *    e totais pelos layouts mais comuns. PDF de foto/escaneado nao tem texto: avisa para digitar a chave.
 * O resultado SEMPRE passa pela tela para o usuario conferir.
 */
public final class LeitorDocumento {

    private LeitorDocumento() { }

    // =====================================================================
    // XML
    // =====================================================================

    public static DocumentoCompra deXml(File f) throws Exception {
        DocumentoCompra d = deXml(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        d.arquivo = f.getName();
        return d;
    }

    public static DocumentoCompra deXml(String xml) throws Exception {
        String x = xml.charAt(0) == '﻿' ? xml.substring(1) : xml;
        if (!x.contains("infNFe")) return xmlGenerico(x);
        NotaEntrada n = LeitorNFe.nota(x);
        DocumentoCompra d = new DocumentoCompra();
        d.origem = DocumentoCompra.XML;
        d.chave = n.chave;
        d.modelo = n.chave.substring(20, 22);
        d.numero = n.numero;
        d.serie = n.serie;
        d.emissao = n.dataEmissao;
        d.emitente.cpfCnpj = n.cnpjEmitente;
        d.emitente.nome = n.nomeEmitente;
        d.emitente.ie = n.ieEmitente;
        d.emitente.uf = n.ufEmitente;
        d.valorTotal = n.valor;
        d.duplicatas.addAll(n.duplicatas);
        d.formaPagamento = LeitorNFe.formaPagamento(x);
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(x.getBytes(StandardCharsets.UTF_8)));
        Element inf = primeiro(doc.getDocumentElement(), "infNFe");
        Element emit = primeiro(inf, "emit");
        d.emitente.fantasia = texto(emit, "xFant");
        Element end = primeiro(emit, "enderEmit");
        d.emitente.logradouro = texto(end, "xLgr");
        d.emitente.numero = texto(end, "nro");
        d.emitente.bairro = texto(end, "xBairro");
        d.emitente.municipio = texto(end, "xMun");
        d.emitente.cep = texto(end, "CEP");
        d.emitente.telefone = texto(end, "fone");
        Element dest = primeiro(inf, "dest");
        if (dest != null) {
            d.destinatarioDoc = texto(dest, "CNPJ");
            if (d.destinatarioDoc.isEmpty()) d.destinatarioDoc = texto(dest, "CPF");
            d.destinatarioNome = texto(dest, "xNome");
        }
        Element tot = primeiro(primeiro(inf, "total"), "ICMSTot");
        d.desconto = num(texto(tot, "vDesc"));
        for (NotaEntrada.Item it : n.itens) {
            DocumentoCompra.Item i = new DocumentoCompra.Item();
            i.codigo = it.codigo;
            i.ean = it.temEan() ? it.ean : "";
            i.descricao = it.descricao;
            i.ncm = it.ncm;
            i.unidade = it.unidade.isEmpty() ? "UN" : it.unidade.toUpperCase();
            i.quantidade = it.quantidade;
            i.valorUnitario = it.valorUnitario;
            // custo real do item: produto - desconto + frete/seguro/outros + IPI + ST (o mesmo da entrada no estoque)
            i.valorTotal = it.valorCusto.setScale(2, RoundingMode.HALF_UP);
            d.itens.add(i);
        }
        return d;
    }

    /**
     * XML que nao e NF-e/NFC-e: NFS-e (ABRASF e padrao nacional), CT-e e outros. Le prestador/emitente,
     * tomador, numero, data, valor e a discriminacao do servico (sem itens: e despesa de servico).
     */
    static DocumentoCompra xmlGenerico(String x) throws Exception {
        DocumentoCompra d = new DocumentoCompra();
        d.origem = DocumentoCompra.XML;
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(x.getBytes(StandardCharsets.UTF_8)));
        Element raiz = doc.getDocumentElement();
        Element inf = qualquer(raiz, "infCte");
        if (inf != null) {
            String id = inf.getAttribute("Id").replaceAll("\\D", "");
            if (DocumentoCompra.chaveValida(id)) d.aplicarChave(id);
            d.modelo = "57";
            d.emissao = null;
        } else if (qualquer(raiz, "InfNfse") != null || qualquer(raiz, "infNFSe") != null || qualquer(raiz, "Nfse") != null || qualquer(raiz, "NFSe") != null) {
            d.modelo = DocumentoCompra.NFSE;
            inf = qualquer(raiz, "InfNfse");
            if (inf == null) inf = qualquer(raiz, "infNFSe");
        } else {
            d.modelo = "";
            d.tipoTexto = "Documento XML";
            d.avisos.add("XML não reconhecido como NF-e, NFC-e, CT-e ou NFS-e: confira os dados.");
        }
        if (inf == null) inf = raiz;
        Element emit = null;
        for (String n : new String[]{"PrestadorServico", "Prestador", "prest", "emit", "Emitente"}) {
            emit = qualquer(inf, n);
            if (emit == null) emit = qualquer(raiz, n);
            if (emit != null) break;
        }
        if (emit == null) emit = inf;
        d.emitente.cpfCnpj = primeiroTexto(emit, "Cnpj", "CNPJ", "Cpf", "CPF").replaceAll("\\D", "");
        d.emitente.nome = primeiroTexto(emit, "RazaoSocial", "xNome", "Nome", "NomeFantasia").toUpperCase();
        d.emitente.fantasia = primeiroTexto(emit, "NomeFantasia", "xFant");
        d.emitente.ie = primeiroTexto(emit, "InscricaoEstadual", "IE");
        d.emitente.logradouro = primeiroTexto(emit, "Endereco", "xLgr");
        d.emitente.numero = primeiroTexto(emit, "Numero", "nro");
        d.emitente.bairro = primeiroTexto(emit, "Bairro", "xBairro");
        d.emitente.municipio = primeiroTexto(emit, "xMun");
        d.emitente.uf = primeiroTexto(emit, "Uf", "UF");
        d.emitente.cep = primeiroTexto(emit, "Cep", "CEP").replaceAll("\\D", "");
        for (String n : new String[]{"TomadorServico", "Tomador", "toma", "dest", "toma3", "toma4"}) {
            Element t = qualquer(inf, n);
            if (t == null) continue;
            d.destinatarioDoc = primeiroTexto(t, "Cnpj", "CNPJ", "Cpf", "CPF").replaceAll("\\D", "");
            d.destinatarioNome = primeiroTexto(t, "RazaoSocial", "xNome", "Nome");
            if (!d.destinatarioDoc.isEmpty()) break;
        }
        if (d.numero == 0) {
            String nn = primeiroTexto(inf, "Numero", "nNFSe", "nCT", "nDFSe").replaceAll("\\D", "");
            if (nn.length() > 9) nn = nn.substring(nn.length() - 9);
            if (!nn.isEmpty()) d.numero = Integer.parseInt(nn);
        }
        d.emissao = dataXml(primeiroTexto(inf, "DataEmissao", "dhEmi", "dEmi", "dhProc", "DataEmissaoRps", "Competencia"));
        for (String tg : new String[]{"ValorLiquidoNfse", "vLiq", "vTPrest", "ValorServicos", "vServ", "vServPrest", "vNF", "ValorTotal", "vTotal", "vPrest"}) {
            String v = primeiroTexto(inf, tg);
            if (v.isEmpty()) v = primeiroTexto(raiz, tg);
            if (!v.isEmpty() && num(v).signum() > 0) { d.valorTotal = num(v); break; }
        }
        String disc = primeiroTexto(inf, "Discriminacao", "xDescServ", "xServ", "xObs");
        if (disc.isEmpty()) disc = primeiroTexto(raiz, "Discriminacao", "xDescServ");
        d.observacao = disc.replaceAll("\\s+", " ").trim();
        if (d.emitente.nome.isEmpty()) d.avisos.add("Nome do prestador/emitente não encontrado: use Receita ou digite.");
        if (d.valorTotal.signum() <= 0) d.avisos.add("Valor não encontrado no XML: informe o valor.");
        if (d.emissao == null) d.avisos.add("Data de emissão não encontrada: informe a data.");
        return d;
    }

    private static Element qualquer(Element raiz, String nome) {
        if (raiz == null) return null;
        if (raiz.getTagName().equals(nome) || raiz.getTagName().endsWith(":" + nome)) return raiz;
        NodeList nl = raiz.getElementsByTagName("*");
        for (int i = 0; i < nl.getLength(); i++) {
            String t = ((Element) nl.item(i)).getTagName();
            if (t.equals(nome) || t.endsWith(":" + nome)) return (Element) nl.item(i);
        }
        return null;
    }

    /** Texto do primeiro elemento-folha com um dos nomes. */
    private static String primeiroTexto(Element raiz, String... nomes) {
        if (raiz == null) return "";
        for (String n : nomes) {
            NodeList nl = raiz.getElementsByTagName("*");
            for (int i = 0; i < nl.getLength(); i++) {
                Element e = (Element) nl.item(i);
                String t = e.getTagName();
                if (!(t.equals(n) || t.endsWith(":" + n))) continue;
                if (e.getElementsByTagName("*").getLength() > 0) continue;
                String v = e.getTextContent() == null ? "" : e.getTextContent().trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static Date dataXml(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        String t = s.trim();
        try {
            return Date.from(java.time.OffsetDateTime.parse(t).toInstant());
        } catch (Exception e) {
            try {
                return Date.from(java.time.LocalDateTime.parse(t.length() > 19 ? t.substring(0, 19) : t).atZone(java.time.ZoneId.systemDefault()).toInstant());
            } catch (Exception e2) {
                try {
                    return new SimpleDateFormat("yyyy-MM-dd").parse(t.substring(0, Math.min(10, t.length())));
                } catch (Exception e3) {
                    return null;
                }
            }
        }
    }

    // =====================================================================
    // PDF
    // =====================================================================

    /** CNPJ da empresa (para nao confundir com o fornecedor em boletos e contas). */
    public static volatile String cnpjEmpresa = "";

    public static String textoPdf(File f) throws Exception {
        PdfReader r = new PdfReader(f.getAbsolutePath());
        try {
            StringBuilder sb = new StringBuilder();
            for (int p = 1; p <= r.getNumberOfPages(); p++) sb.append(PdfTextExtractor.getTextFromPage(r, p)).append('\n');
            return sb.toString();
        } finally {
            r.close();
        }
    }

    public static DocumentoCompra dePdf(File f) throws Exception {
        String t = textoPdf(f);
        DocumentoCompra d;
        if (t.replaceAll("\\s", "").length() < 30) {
            d = new DocumentoCompra();
            d.avisos.add("O PDF não tem texto (é foto ou documento escaneado). Se for cupom/nota, digite a CHAVE DE ACESSO (44 números): "
                    + "o sistema preenche o fornecedor, o número e a data. Se for boleto/conta, digite o fornecedor, o valor e o vencimento.");
        } else {
            d = deTexto(t);
        }
        d.origem = DocumentoCompra.PDF;
        d.arquivo = f.getName();
        return d;
    }

    private static final Pattern P_DOC = Pattern.compile("(?<!\\d)(\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}|\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2})(?!\\d)");
    private static final Pattern P_DATA = Pattern.compile("(?<!\\d)(\\d{2}/\\d{2}/\\d{4})(?:\\s+(\\d{2}:\\d{2}(?::\\d{2})?))?");
    private static final String VAL = "(\\d{1,3}(?:\\.\\d{3})*,\\d{2})";
    private static final String QTD = "(\\d{1,9}(?:[.,]\\d{1,4})?)";
    private static final String VUN = "(\\d{1,3}(?:\\.\\d{3})*,\\d{2,10})";
    /** NFC-e: [item] codigo descricao qtd UN [x] vl.unit vl.total */
    private static final Pattern P_ITEM_NFCE = Pattern.compile("^(?:(\\d{1,3})\\s+)?(\\S+)\\s+(.+?)\\s+" + QTD + "\\s*([A-Za-z]{1,6}\\d?)\\s*[xX*]?\\s*" + VUN
            + "\\s+(?:R\\$\\s*)?" + VAL + "\\s*[A-Z]?\\s*$");
    /** NF-e (DANFE): codigo descricao NCM CST CFOP UN qtd vl.unit vl.total [bc icms ipi aliquotas...] */
    private static final Pattern P_ITEM_NFE = Pattern.compile("^(\\S+)\\s+(.+?)\\s+(\\d{8})\\s+(\\d{3,4})\\s+(\\d{4})\\s+(\\S{1,6})\\s+"
            + "([\\d.]*\\d(?:,\\d+)?)\\s+([\\d.]*\\d,\\d+)\\s+([\\d.]*\\d,\\d+)(?:\\s+[\\d.,%]+)*\\s*$");

    /** Reconhece o documento a partir do texto do PDF (publico para teste). */
    public static DocumentoCompra deTexto(String texto) {
        DocumentoCompra d = new DocumentoCompra();
        List<String> linhas = new ArrayList<>();
        for (String l : texto.replace(' ', ' ').split("\\r?\\n")) {
            String s = l.trim().replaceAll("\\s+", " ");
            if (!s.isEmpty()) linhas.add(s);
        }
        String sem = sem(texto);
        boolean nfe = sem.contains("DANFE") && !sem.contains("CONSUMIDOR ELETRONICA") && !sem.contains("NFC-E") && !sem.contains("NFCE");
        if (sem.contains("NFC-E") || sem.contains("CONSUMIDOR ELETRONICA") || sem.contains("NFCE")) d.modelo = "65";
        else if (nfe) d.modelo = "55";

        // ---------- chave de acesso
        String chave = acharChave(texto);
        if (chave != null) d.aplicarChave(chave);
        else d.avisos.add("Chave de acesso não encontrada no PDF: confira número, série e data (ou digite a chave).");

        // ---------- emitente e destinatario
        List<String> docs = new ArrayList<>();
        Matcher m = P_DOC.matcher(texto);
        while (m.find()) {
            String x = m.group(1).replaceAll("\\D", "");
            if (!docs.contains(x)) docs.add(x);
        }
        if (d.emitente.cpfCnpj.isEmpty()) {
            // o CNPJ da propria empresa (pagador / tomador / destinatario) nao e o fornecedor
            for (String x : docs) if (x.length() == 14 && !x.equals(cnpjEmpresa)) { d.emitente.cpfCnpj = x; break; }
        }
        for (String x : docs) {
            if (!x.equals(d.emitente.cpfCnpj)) { d.destinatarioDoc = x; break; }
        }
        d.emitente.nome = nomeEmitente(linhas, d.emitente.cpfCnpj);
        if (d.emitente.nome.isEmpty()) d.avisos.add("Nome do fornecedor não reconhecido: use o botão Receita ou digite.");
        if (!d.destinatarioDoc.isEmpty()) d.destinatarioNome = nomeAntes(linhas, d.destinatarioDoc);
        Matcher ie = Pattern.compile("(?:INSCRI[^ ]* ESTADUAL|\\bI\\.?E\\.?)\\s*:?\\s*(\\d[\\d.\\-/]{7,})").matcher(sem);
        if (ie.find()) d.emitente.ie = ie.group(1).replaceAll("\\D", "");

        // ---------- data
        Date doMes = d.emissao;
        d.emissao = dataEmissao(linhas, d.emissao, chave);
        if (d.emissao == null) d.avisos.add("Data de emissão não encontrada: informe a data.");
        else if (d.emissao == doMes) d.avisos.add("Data de emissão não encontrada: usado o mês da chave. Confira o dia.");

        // ---------- itens
        lerItens(linhas, d, nfe);

        // ---------- totais
        BigDecimal total = valorApos(linhas, new String[]{"VALOR A PAGAR", "TOTAL A PAGAR", "VALOR PAGO", "VALOR TOTAL DA NOTA", "V. TOTAL DA NOTA", "VALOR TOTAL R$",
                "TOTAL R$", "VALOR TOTAL", "VALOR DO DOCUMENTO", "VALOR COBRADO", "VALOR LIQUIDO", "VALOR DA FATURA", "TOTAL DA FATURA", "VALOR DA CONTA"});
        // ---------- boleto / conta (codigo de barras): valor e vencimento
        Object[] bol = boleto(texto);
        if (bol != null) {
            if (total == null && bol[0] != null) total = (BigDecimal) bol[0];
            if (bol[1] != null) d.vencimento = (Date) bol[1];
        }
        Date venc = dataApos(linhas, new String[]{"DATA DE VENCIMENTO", "VENCIMENTO", "VENCTO", "PAGAR ATE", "PAGAVEL ATE"});
        if (venc != null) d.vencimento = venc;
        if (chave == null && !nfe && !"65".equals(d.modelo)) generico(d, linhas, sem, bol != null);
        BigDecimal soma = d.somaItens();
        if (total == null && d.itens.isEmpty() && chave == null) total = maiorValor(texto);
        if (total != null) d.valorTotal = total;
        else if (soma.signum() > 0) {
            d.valorTotal = soma;
            d.avisos.add("Valor total não encontrado: usada a soma dos itens.");
        } else {
            d.avisos.add("Valor total não encontrado: informe o valor.");
        }
        BigDecimal desc = valorApos(linhas, new String[]{"DESCONTOS R$", "DESCONTO R$", "DESCONTOS", "DESCONTO"});
        if (desc != null && desc.signum() > 0 && desc.compareTo(d.valorTotal) < 0) d.desconto = desc;
        else if (soma.compareTo(d.valorTotal) > 0) d.desconto = soma.subtract(d.valorTotal);

        // ---------- forma de pagamento
        d.formaPagamento = forma(sem);
        return d;
    }

    /** Chave de acesso: 44 digitos (juntos, em grupos de 4 ou quebrados em mais de uma linha) com digito valido. */
    static String acharChave(String texto) {
        Matcher m = Pattern.compile("(?<!\\d)\\d{44}(?!\\d)").matcher(texto.replaceAll("(?<=\\d)[ .](?=\\d)", ""));
        while (m.find()) if (chaveFiscal(m.group())) return m.group();
        // grupos de 4 digitos que podem vir quebrados (o fim da chave em outra linha)
        String[] tk = texto.split("\\s+");
        for (int i = 0; i < tk.length; i++) {
            if (!tk[i].matches("\\d{4}")) continue;
            StringBuilder sb = new StringBuilder();
            int pulos = 0;
            for (int j = i; j < tk.length && sb.length() < 44 && pulos < 40; j++) {
                if (tk[j].matches("\\d{4}")) sb.append(tk[j]);
                else if (sb.length() >= 32) pulos++;     // texto no meio (outra coluna do DANFE)
                else break;
            }
            if (sb.length() == 44 && chaveFiscal(sb.toString())) return sb.toString();
        }
        return null;
    }

    /** Chave de NF-e/NFC-e/CT-e: digito valido, UF 11..53 e modelo 55, 65 ou 57 (nao confunde com codigo de barras de boleto). */
    static boolean chaveFiscal(String c) {
        if (!DocumentoCompra.chaveValida(c)) return false;
        int uf = Integer.parseInt(c.substring(0, 2));
        String mod = c.substring(20, 22);
        return uf >= 11 && uf <= 53 && ("55".equals(mod) || "65".equals(mod) || "57".equals(mod));
    }

    // =====================================================================
    // BOLETO / CONTA / RECIBO
    // =====================================================================

    /** Tipo, fornecedor e numero de documentos que nao sao nota fiscal. */
    private static void generico(DocumentoCompra d, List<String> linhas, String sem, boolean temBoleto) {
        String tipo;
        if (sem.contains("ENERGIA ELETRICA") || sem.contains("CONSUMO DE ENERGIA") || sem.contains("KWH")) tipo = "Conta de energia";
        else if (sem.contains("SANEAMENTO") || sem.contains("CONSUMO DE AGUA") || sem.contains("AGUA E ESGOTO") || sem.contains("ESGOTO")) tipo = "Conta de água";
        else if (sem.contains("TELEFON") || sem.contains("INTERNET") || sem.contains("BANDA LARGA") || sem.contains("TELECOM")) tipo = "Telefone / internet";
        else if (sem.contains("ALUGUEL") || sem.contains("LOCACAO")) tipo = "Aluguel";
        else if (sem.contains("NFS-E") || sem.contains("NOTA FISCAL DE SERVICO") || sem.contains("NOTA FISCAL ELETRONICA DE SERVICO")) tipo = "NFS-e";
        else if (sem.contains("RECIBO")) tipo = "Recibo";
        else if (temBoleto || sem.contains("BENEFICIARIO") || sem.contains("CEDENTE") || sem.contains("LINHA DIGITAVEL")) tipo = "Boleto";
        else if (sem.contains("FATURA")) tipo = "Fatura";
        else tipo = "Documento";
        d.tipoTexto = tipo;
        d.modelo = "NFS-e".equals(tipo) ? DocumentoCompra.NFSE : "Recibo".equals(tipo) || "Documento".equals(tipo) ? "" : DocumentoCompra.BOLETO;
        // nome: "Beneficiario: FULANO LTDA", "Prestador: ...", "Razao social: ..."
        Pattern pn = Pattern.compile("(?i)(benefici[aá]rio|cedente|prestador(?: de servi[cç]os?)?|raz[aã]o social|emitente)\\s*:?\\s*(.+)");
        for (String l : linhas) {
            Matcher m = pn.matcher(l);
            if (!m.find()) continue;
            String n = m.group(2).replaceAll("(?i)\\s*-?\\s*(CNPJ|CPF)\\b.*$", "").replaceAll("[\\d./-]{11,}.*$", "").replaceAll("[-:|\\s]+$", "").trim();
            if (n.length() >= 3 && !sem(n).startsWith("CNPJ") && !n.matches(".*\\d{5,}.*")) {
                d.emitente.nome = n.toUpperCase();
                break;
            }
        }
        Matcher nd = Pattern.compile("(?i)(n[ºo°.]?\\s*(?:do\\s+)?documento|fatura\\s*n[ºo°]?|n[uú]mero\\s*da\\s*nota|nota\\s*n[ºo°]?|n[uú]mero\\s*do\\s*recibo|recibo\\s*n[ºo°]?)\\s*:?\\s*(\\d{1,9})(?!\\d)")
                .matcher(String.join("\n", linhas));
        if (nd.find()) d.numero = Integer.parseInt(nd.group(2));
        // avisos de nota fiscal nao valem para boleto / conta / recibo
        d.avisos.removeIf(x -> x.startsWith("Chave de acesso não encontrada") || x.startsWith("Itens não reconhecidos")
                || (x.startsWith("Nome do fornecedor não reconhecido") && !d.emitente.nome.isEmpty()));
        if (d.emitente.nome.isEmpty()) d.avisos.add("Nome do fornecedor não reconhecido: use o botão Receita (pelo CNPJ) ou digite.");
        d.avisos.add(tipo + " (não é cupom/nota de mercadoria): confira fornecedor, valor e vencimento. Sem itens, entra só como despesa.");
    }

    /**
     * Linha digitavel do boleto bancario (47 numeros) ou de conta de consumo/arrecadacao (48 numeros, comeca com 8):
     * devolve {valor, vencimento} (podem ser null).
     */
    static Object[] boleto(String texto) {
        String t = texto.replace(' ', ' ');
        Matcher m = Pattern.compile("(?<!\\d)(\\d{5})\\.?(\\d{5})\\s*(\\d{5})\\.?(\\d{6})\\s*(\\d{5})\\.?(\\d{6})\\s*(\\d)\\s*(\\d{14})(?!\\d)").matcher(t);
        if (m.find()) {
            String campo5 = m.group(8);
            int fator = Integer.parseInt(campo5.substring(0, 4));
            BigDecimal valor = new BigDecimal(campo5.substring(4)).movePointLeft(2);
            return new Object[]{valor.signum() > 0 ? valor : null, fator == 0 ? null : vencimentoFator(fator)};
        }
        Matcher a = Pattern.compile("(?<!\\d)(8\\d{10})\\s*-?\\s*\\d\\s+(\\d{11})\\s*-?\\s*\\d\\s+(\\d{11})\\s*-?\\s*\\d\\s+(\\d{11})\\s*-?\\s*\\d(?!\\d)").matcher(t);
        if (a.find()) {
            String cb = a.group(1) + a.group(2) + a.group(3) + a.group(4);
            char id = cb.charAt(2);
            BigDecimal valor = id == '6' || id == '7' ? new BigDecimal(cb.substring(4, 15)).movePointLeft(2) : null;
            return new Object[]{valor != null && valor.signum() > 0 ? valor : null, null};
        }
        return null;
    }

    /** Fator de vencimento: base 07/10/1997 ou, a partir de 22/02/2025, recomeca em 1000. Fica a data mais perto de hoje. */
    static Date vencimentoFator(int fator) {
        java.time.LocalDate b1 = java.time.LocalDate.of(1997, 10, 7).plusDays(fator);
        java.time.LocalDate b2 = java.time.LocalDate.of(2025, 2, 22).plusDays(fator - 1000L);
        java.time.LocalDate hoje = java.time.LocalDate.now();
        long d1 = Math.abs(java.time.temporal.ChronoUnit.DAYS.between(hoje, b1)), d2 = Math.abs(java.time.temporal.ChronoUnit.DAYS.between(hoje, b2));
        java.time.LocalDate r = fator >= 1000 && d2 < d1 ? b2 : b1;
        return Date.from(r.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
    }

    /** Data que vem depois do rotulo (mesma linha ou a de baixo). */
    private static Date dataApos(List<String> linhas, String[] rotulos) {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        for (String r : rotulos) {
            for (int i = 0; i < linhas.size(); i++) {
                String s = sem(linhas.get(i));
                int k = s.indexOf(r);
                if (k < 0) continue;
                for (int j = i; j <= Math.min(i + 1, linhas.size() - 1); j++) {
                    String alvo = j == i ? linhas.get(i).substring(Math.min(k, linhas.get(i).length())) : linhas.get(j);
                    Matcher m = Pattern.compile("(?<!\\d)(\\d{2}/\\d{2}/\\d{4})").matcher(alvo);
                    if (m.find()) {
                        try { return f.parse(m.group(1)); } catch (Exception ignorado) { }
                    }
                }
            }
        }
        return null;
    }

    /** Maior valor "R$ x" do texto (ultimo recurso para contas / recibos). */
    private static BigDecimal maiorValor(String texto) {
        Matcher m = Pattern.compile("R\\$\\s*" + VAL).matcher(texto);
        BigDecimal maior = null;
        while (m.find()) {
            BigDecimal v = num(m.group(1));
            if (maior == null || v.compareTo(maior) > 0) maior = v;
        }
        return maior;
    }

    private static final String[] PALAVRAS_DANFE = {"DANFE", "DOCUMENTO", "AUXILIAR", "NOTA FISCAL", "ELETRONICA", "CHAVE", "ENTRADA", "SAIDA",
            "CONSULTA", "IDENTIFICACAO", "EMITENTE", "RECEBEMOS", "FOLHA", "SERIE", "NATUREZA", "PROTOCOLO", "CONSUMIDOR", "NFC-E", "NF-E",
            "CNPJ", "INSCRICAO", "ESTADUAL", "VIA", "EMISSAO", "DATA", "HOMOLOGACAO", "SEM VALOR", "CODIGO", "DESCRICAO", "TOTAL", "VALOR", "QTD", "PAGAMENTO"};

    /** Nome do emitente: linhas em MAIUSCULAS (sem numeros) antes do CNPJ / da chave; junta ate 2 linhas seguidas. */
    static String nomeEmitente(List<String> linhas, String cnpj) {
        int lim = Math.min(linhas.size(), 40);
        for (int i = 0; i < lim; i++) {
            String s = sem(linhas.get(i));
            if (s.contains("CHAVE DE ACESSO") || (!cnpj.isEmpty() && s.replaceAll("\\D", "").contains(cnpj))) { lim = i; break; }
        }
        // "RAZAO SOCIAL LTDA CNPJ: 00.000..." na mesma linha
        if (!cnpj.isEmpty()) {
            for (String l : linhas) {
                String s = sem(l);
                int k = s.indexOf("CNPJ");
                if (k > 3 && s.replaceAll("\\D", "").contains(cnpj)) {
                    String antes = l.substring(0, k).replaceAll("[-:|]+\\s*$", "").trim();
                    if (nomeValido(antes)) return antes.toUpperCase();
                }
            }
        }
        StringBuilder nome = new StringBuilder();
        int usadas = 0, ultima = -10;
        for (int i = 0; i < lim && usadas < 2; i++) {
            String l = linhas.get(i);
            if (!nomeValido(l)) {
                if (usadas > 0 && i - ultima > 2) break;
                continue;
            }
            if (usadas > 0 && i - ultima > 2) break;
            if (nome.length() > 0) nome.append(' ');
            nome.append(l.trim());
            usadas++;
            ultima = i;
        }
        return nome.toString().toUpperCase();
    }

    private static boolean nomeValido(String l) {
        String t = l.trim();
        if (t.length() < 3 || t.matches(".*\\d.*")) return false;
        if (!t.equals(t.toUpperCase(new Locale("pt", "BR")))) return false;   // so maiusculas (endereco costuma ter minusculas)
        if (!t.matches("[\\p{L} &.,'/\\-]+")) return false;
        String s = sem(t);
        for (String p : PALAVRAS_DANFE) if (s.contains(p)) return false;
        return true;
    }

    /** Nome que vem antes do CPF/CNPJ na mesma linha (destinatario do DANFE). */
    private static String nomeAntes(List<String> linhas, String doc) {
        for (String l : linhas) {
            Matcher m = P_DOC.matcher(l);
            while (m.find()) {
                if (!m.group(1).replaceAll("\\D", "").equals(doc)) continue;
                String a = l.substring(0, m.start()).replaceAll("(?i)\\b(CONSUMIDOR|CPF|CNPJ|PAGADOR|SACADO|CLIENTE|TOMADOR|DESTINAT[AÁ]RIO|NOME)\\b|:|-", " ")
                        .replaceAll("\\s+", " ").trim();
                if (a.length() >= 3 && !a.matches(".*\\d.*")) return a.toUpperCase();
            }
        }
        return "";
    }

    private static Date dataEmissao(List<String> linhas, Date daChave, String chave) {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
        SimpleDateFormat f2 = new SimpleDateFormat("dd/MM/yyyy");
        f.setLenient(false);
        f2.setLenient(false);
        String aamm = chave == null ? null : chave.substring(2, 6);
        Date primeiraDoMes = null, primeira = null;
        for (int i = 0; i < linhas.size(); i++) {
            String s = sem(linhas.get(i));
            boolean rotulo = s.contains("EMISSAO") || s.contains("EMITIDA");
            for (int k = i; k <= Math.min(i + (rotulo ? 2 : 0), linhas.size() - 1); k++) {
                Matcher m = P_DATA.matcher(linhas.get(k));
                while (m.find()) {
                    Date dt;
                    try {
                        dt = m.group(2) != null ? f.parse(m.group(1) + " " + (m.group(2).length() == 5 ? m.group(2) + ":00" : m.group(2))) : f2.parse(m.group(1));
                    } catch (Exception e) {
                        continue;
                    }
                    String mes = m.group(1).substring(8, 10) + m.group(1).substring(3, 5);
                    if (rotulo && (aamm == null || aamm.equals(mes))) return dt;
                    if (primeira == null) primeira = dt;
                    if (primeiraDoMes == null && aamm != null && aamm.equals(mes)) primeiraDoMes = dt;
                }
            }
        }
        if (primeiraDoMes != null) return primeiraDoMes;
        if (daChave != null) return daChave;
        return primeira;
    }

    /**
     * Layout da CONSULTA PUBLICA da NFC-e no site da SEFAZ (pagina "Consulta Resumida" salva em PDF):
     *   FERM PO ROYAL 250G (Codigo: 5667 ) Vl. Total
     *   Qtde.:1 UN: La Vl. Unit.:   11,29 11,29
     * (outras SEFAZ: "Qtde.:", "UN:", "Vl. Unit.:" e "Vl. Total" em linhas separadas). Itens iguais sao somados.
     */
    static List<DocumentoCompra.Item> itensConsultaSefaz(List<String> linhas) {
        List<DocumentoCompra.Item> l = new ArrayList<>();
        Pattern ini = Pattern.compile("^(.+?)\\s*\\(\\s*C[oó]d(?:igo|\\.)?\\s*:?\\s*([^)\\s]*)\\s*\\)(.*)$", Pattern.CASE_INSENSITIVE);
        Pattern pq = Pattern.compile("(?i)Qtde?\\.?\\s*:?\\s*(\\d+(?:[.,]\\d+)?)");
        Pattern pu = Pattern.compile("(?i)\\bUN\\s*:\\s*([A-Za-z]{1,6}\\d?)");
        Pattern pv = Pattern.compile("(?i)Vl\\.?\\s*Unit\\.?\\s*:?\\s*(\\d{1,3}(?:\\.\\d{3})*(?:,\\d{1,10})?)");
        Pattern pt = Pattern.compile("(?<![\\d,.])(\\d{1,3}(?:\\.\\d{3})*,\\d{2})(?![\\d,])");
        StringBuilder bloco = null;
        String desc = null, cod = null;
        List<String[]> blocos = new ArrayList<>();
        for (String linha : juntarCodigo(linhas)) {
            String sx = sem(linha);
            Matcher m = ini.matcher(linha);
            boolean fim = sx.startsWith("QTD. TOTAL") || sx.startsWith("QTD TOTAL") || sx.startsWith("VALOR TOTAL") || sx.startsWith("VALOR A PAGAR");
            if (m.matches() || fim) {
                if (bloco != null) blocos.add(new String[]{desc, cod, bloco.toString()});
                bloco = null;
                if (fim) continue;
                desc = m.group(1).trim();
                cod = m.group(2).trim();
                bloco = new StringBuilder(m.group(3));
                continue;
            }
            if (bloco != null) bloco.append(' ').append(linha);
        }
        if (bloco != null) blocos.add(new String[]{desc, cod, bloco.toString()});
        for (String[] b : blocos) {
            String t = b[2];
            // tira os "Vl. Unit.: 0,3" para nao confundir com o total
            Matcher mv = pv.matcher(t);
            BigDecimal vu = null;
            String resto = t;
            if (mv.find()) {
                vu = num(mv.group(1));
                resto = t.substring(0, mv.start()) + " " + t.substring(mv.end());
            }
            Matcher mq = pq.matcher(resto);
            BigDecimal q = mq.find() ? num(mq.group(1)) : BigDecimal.ONE;
            if (mq.find(0)) resto = resto.substring(0, mq.start()) + " " + resto.substring(mq.end());
            Matcher mu = pu.matcher(resto);
            String un = mu.find() ? mu.group(1).toUpperCase() : "UN";
            BigDecimal tot = null;
            Matcher mt = pt.matcher(resto);
            while (mt.find()) tot = num(mt.group(1));
            if (tot == null && vu != null) tot = vu.multiply(q).setScale(2, java.math.RoundingMode.HALF_UP);
            if (tot == null || tot.signum() <= 0 || b[0] == null || b[0].isEmpty()) continue;
            DocumentoCompra.Item it = new DocumentoCompra.Item();
            it.codigo = b[1];
            if (b[1].matches("\\d{8,14}")) it.ean = b[1];
            it.descricao = b[0].toUpperCase();
            it.quantidade = q.signum() > 0 ? q : BigDecimal.ONE;
            it.unidade = un;
            it.valorTotal = tot;
            it.valorUnitario = vu != null ? vu : tot.divide(it.quantidade, 4, java.math.RoundingMode.HALF_UP);
            // mesmo item repetido (mesmo codigo e preco): soma
            DocumentoCompra.Item igual = null;
            for (DocumentoCompra.Item x : l) {
                if (x.codigo.equals(it.codigo) && x.descricao.equals(it.descricao) && x.valorUnitario.compareTo(it.valorUnitario) == 0 && x.unidade.equals(it.unidade)) { igual = x; break; }
            }
            if (igual != null) {
                igual.quantidade = igual.quantidade.add(it.quantidade);
                igual.valorTotal = igual.valorTotal.add(it.valorTotal);
            } else {
                l.add(it);
            }
        }
        return l;
    }

    /**
     * Consulta da SEFAZ que chega com cada pedaco numa linha (texto do celular / HTML com quebras):
     * "Produto" / "(Código:" / "226" / ")" vira "Produto (Código: 226 )" para o leitor de itens.
     */
    static List<String> juntarCodigo(List<String> linhas) {
        List<String> r = new ArrayList<>();
        Pattern abre = Pattern.compile("^\\(\\s*C[oó]d(?:igo|\\.)?\\s*:?.*$", Pattern.CASE_INSENSITIVE);
        for (int i = 0; i < linhas.size(); i++) {
            String l = linhas.get(i);
            if (abre.matcher(l).matches() && !r.isEmpty()) {
                StringBuilder sb = new StringBuilder(l);
                int j = i;
                while (sb.indexOf(")") < 0 && j + 1 < linhas.size() && j - i < 3) sb.append(' ').append(linhas.get(++j));
                if (sb.indexOf(")") >= 0) {
                    int k = r.size() - 1;
                    r.set(k, r.get(k) + " " + sb);
                    i = j;
                    continue;
                }
            }
            r.add(l);
        }
        return r;
    }

    private static void lerItens(List<String> linhas, DocumentoCompra d, boolean nfe) {
        List<DocumentoCompra.Item> sefaz = itensConsultaSefaz(linhas);
        if (!sefaz.isEmpty()) {
            d.itens.addAll(sefaz);
            return;
        }
        boolean dentro = false;
        String pendente = null;
        DocumentoCompra.Item ultimo = null;
        for (String l : linhas) {
            String s = sem(l);
            if (s.contains("DADOS DOS PRODUTOS") || (s.contains("DESCRI") && (s.contains("QTD") || s.contains("QUANT") || s.contains("VL")
                    || s.contains("VALOR") || s.contains("UN")))) {
                dentro = true;
                pendente = null;
                continue;
            }
            if (!dentro) continue;
            if (s.startsWith("QTD. TOTAL") || s.startsWith("QTDE. TOTAL") || s.startsWith("QTD TOTAL") || s.contains("TOTAL DE ITENS")
                    || s.startsWith("VALOR TOTAL") || s.startsWith("VALOR A PAGAR") || s.contains("DADOS ADICIONAIS") || s.contains("CALCULO DO ISSQN")
                    || s.startsWith("SUBTOTAL") || s.startsWith("TOTAL R$")) {
                dentro = false;
                pendente = null;
                continue;
            }
            if (s.startsWith("ICMS ICMS") || s.startsWith("VL. APROX") || s.startsWith("VALOR APROX") || s.startsWith("TRIBUTOS")) continue;
            DocumentoCompra.Item it = nfe ? itemNfe(l) : null;
            if (it == null) it = itemNfce(l);
            if (it == null && pendente != null) it = itemNfce(pendente + " " + l);
            if (it == null && nfe && ultimo != null && !l.matches(".*\\d{8}.*") && l.length() < 120) {
                ultimo.descricao = (ultimo.descricao + " " + l).trim();      // descricao quebrada (DANFE NF-e)
                continue;
            }
            if (it == null) {
                pendente = pendente == null ? l : pendente + " " + l;
                if (pendente.length() > 200) pendente = null;
                continue;
            }
            pendente = null;
            d.itens.add(it);
            ultimo = it;
        }
        // confere qtd x unitario = total
        for (DocumentoCompra.Item it : d.itens) {
            BigDecimal calc = it.quantidade.multiply(it.valorUnitario).setScale(2, RoundingMode.HALF_UP);
            if (calc.subtract(it.valorTotal).abs().compareTo(new BigDecimal("0.05")) > 0 && it.quantidade.signum() > 0) {
                d.avisos.add("Confira o item \"" + it.descricao + "\": " + it.quantidade.stripTrailingZeros().toPlainString() + " x "
                        + it.valorUnitario.toPlainString() + " não dá " + it.valorTotal.toPlainString() + ".");
            }
        }
        if (d.itens.isEmpty()) d.avisos.add("Itens não reconhecidos no PDF: inclua os itens na grade (ou lance um item só com o valor total).");
    }

    static DocumentoCompra.Item itemNfce(String l) {
        Matcher m = P_ITEM_NFCE.matcher(l.trim());
        if (!m.matches()) return null;
        DocumentoCompra.Item it = new DocumentoCompra.Item();
        String cod = m.group(2);
        String desc = m.group(3).trim();
        if (sem(desc).startsWith("CODIGO") || sem(cod).startsWith("CODIGO")) return null;
        it.codigo = cod;
        if (cod.matches("\\d{8,14}")) it.ean = cod;
        it.descricao = desc.toUpperCase();
        it.quantidade = num(m.group(4));
        it.unidade = m.group(5).toUpperCase();
        it.valorUnitario = num(m.group(6));
        it.valorTotal = num(m.group(7));
        return it.valorTotal.signum() > 0 ? it : null;
    }

    static DocumentoCompra.Item itemNfe(String l) {
        Matcher m = P_ITEM_NFE.matcher(l.trim());
        if (!m.matches()) return null;
        DocumentoCompra.Item it = new DocumentoCompra.Item();
        it.codigo = m.group(1);
        it.descricao = m.group(2).trim().toUpperCase();
        it.ncm = m.group(3);
        it.unidade = m.group(6).toUpperCase();
        it.quantidade = num(m.group(7));
        it.valorUnitario = num(m.group(8));
        it.valorTotal = num(m.group(9));
        return it.valorTotal.signum() > 0 ? it : null;
    }

    /** Valor depois do rotulo, na mesma linha ou (DANFE: rotulos numa linha, valores na seguinte) na linha de baixo, na mesma posicao. */
    private static BigDecimal valorApos(List<String> linhas, String[] rotulos) {
        for (String r : rotulos) {
            for (int i = 0; i < linhas.size(); i++) {
                String s = sem(linhas.get(i));
                int k = s.indexOf(r);
                if (k < 0) continue;
                Matcher m = Pattern.compile(VAL).matcher(linhas.get(i).substring(Math.min(k + r.length(), linhas.get(i).length())));
                if (m.find()) return num(m.group(1));
                if (i + 1 < linhas.size()) {
                    List<String> vals = new ArrayList<>();
                    Matcher mv = Pattern.compile("(?<![\\d,])" + VAL + "(?![\\d,])").matcher(linhas.get(i + 1));
                    while (mv.find()) vals.add(mv.group(1));
                    if (vals.isEmpty()) continue;
                    // posicao do rotulo entre os rotulos da linha (DANFE: VALOR DO FRETE VALOR DO SEGURO DESCONTO OUTRAS VALOR TOTAL DA NOTA)
                    int pos = contarRotulos(s.substring(0, k));
                    int total = contarRotulos(s);
                    if (total == vals.size() && pos < vals.size()) return num(vals.get(pos));
                    if (r.contains("TOTAL")) return num(vals.get(vals.size() - 1));
                }
            }
        }
        return null;
    }

    private static int contarRotulos(String s) {
        int n = 0;
        Matcher m = Pattern.compile("VALOR|DESCONTO|OUTRAS|BASE|V\\. TOTAL").matcher(s);
        while (m.find()) n++;
        return n;
    }

    private static String forma(String sem) {
        if (sem.contains("PAGAMENTO INSTANTANEO") || sem.matches("(?s).*\\bPIX\\b.*")) return "PIX";
        if (sem.contains("CARTAO DE CREDITO") || sem.contains("CREDITO ")) return "CARTAO CREDITO";
        if (sem.contains("CARTAO DE DEBITO") || sem.contains("DEBITO ")) return "CARTAO DEBITO";
        if (sem.contains("BOLETO")) return "BOLETO";
        if (sem.contains("DINHEIRO")) return "DINHEIRO";
        if (sem.contains("TRANSFERENCIA")) return "TRANSFERENCIA";
        if (sem.contains("CHEQUE")) return "CHEQUE";
        return "";
    }

    // =====================================================================
    /** Maiusculas sem acento (para comparar rotulos). */
    static String sem(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
    }

    static BigDecimal num(String s) {
        if (s == null || s.trim().isEmpty()) return BigDecimal.ZERO;
        String t = s.trim();
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try {
            return new BigDecimal(t);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static Element primeiro(Element raiz, String nome) {
        if (raiz == null) return null;
        NodeList nl = raiz.getElementsByTagNameNS("*", nome);
        if (nl.getLength() == 0) nl = raiz.getElementsByTagName(nome);
        return nl.getLength() == 0 ? null : (Element) nl.item(0);
    }

    private static String texto(Element raiz, String nome) {
        Element e = primeiro(raiz, nome);
        return e == null || e.getTextContent() == null ? "" : e.getTextContent().trim();
    }
}
