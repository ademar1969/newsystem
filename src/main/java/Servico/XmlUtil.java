package servico;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.File;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Utilitários de XML usados na comunicação com a SEFAZ e na leitura das NF-e.
 * O parser é "namespace aware" e bloqueia DTD/entidades externas (proteção contra XXE).
 */
public final class XmlUtil {

    private XmlUtil() {}

    public static DocumentBuilder novoParser() throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        return dbf.newDocumentBuilder();
    }

    public static Document parse(String xml) throws Exception {
        return novoParser().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    public static Document parse(File arquivo) throws Exception {
        return novoParser().parse(arquivo);
    }

    /** Primeiro elemento descendente com o nome local informado (ignora namespace). */
    public static Element primeiro(Node raiz, String nomeLocal) {
        if (raiz == null) return null;
        NodeList nl = (raiz instanceof Document)
                ? ((Document) raiz).getElementsByTagNameNS("*", nomeLocal)
                : ((Element) raiz).getElementsByTagNameNS("*", nomeLocal);
        return nl.getLength() > 0 ? (Element) nl.item(0) : null;
    }

    /** Texto do primeiro descendente com o nome informado, ou "" se não existir. */
    public static String texto(Node raiz, String nomeLocal) {
        Element e = primeiro(raiz, nomeLocal);
        return e == null ? "" : e.getTextContent().trim();
    }

    /** Valor numérico do primeiro descendente com o nome informado, ou 0 se não existir. */
    public static double numero(Node raiz, String nomeLocal) {
        String t = texto(raiz, nomeLocal);
        return t.isEmpty() ? 0.0 : Double.parseDouble(t);
    }

    /** Serializa sem declaração XML e sem indentação (necessário para não invalidar assinaturas). */
    public static String serializar(Node no) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        t.setOutputProperty(OutputKeys.INDENT, "no");
        StringWriter sw = new StringWriter();
        t.transform(new DOMSource(no), new StreamResult(sw));
        return sw.toString();
    }

    /** Equivalente ao String.isBlank() (Java 11), compativel com Java 8. */
    public static boolean vazio(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** Equivalente ao InputStream.readAllBytes() (Java 9), compativel com Java 8. */
    public static byte[] lerTudo(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    public static String escapar(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
