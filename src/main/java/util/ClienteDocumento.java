package util;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Regras do CPF/CNPJ do cliente (tabela cadastro): normalização, validação dos dígitos
 * e busca de cliente já cadastrado com o mesmo documento, para NUNCA incluir duplicado.
 *
 * A comparação ignora pontuação (., -, /, espaço) e zeros à esquerda, então
 * "012.345.678-90", "01234567890" e "1234567890" são o mesmo cliente.
 */
public final class ClienteDocumento {

    private ClienteDocumento() { }

    /** Só os números. */
    public static String digitos(String doc) {
        return doc == null ? "" : doc.replaceAll("[^0-9]", "");
    }

    /** Chave de comparação: só números e sem zeros à esquerda ("" se não tiver documento). */
    public static String chave(String doc) {
        String d = digitos(doc).replaceFirst("^0+", "");
        return d;
    }

    /**
     * Documento completo para gravar: CPF com 11 e CNPJ com 14 dígitos (repõe os zeros à
     * esquerda perdidos quando o documento foi guardado como número em outro sistema).
     */
    public static String normalizar(String doc) {
        String d = digitos(doc);
        if (d.isEmpty()) return "";
        if (d.length() < 11) return String.format("%11s", d).replace(' ', '0');
        if (d.length() > 11 && d.length() < 14) return String.format("%14s", d).replace(' ', '0');
        return d;
    }

    /** true se for um CPF (11) ou CNPJ (14) com dígitos verificadores corretos. */
    public static boolean valido(String doc) {
        String d = normalizar(doc);
        if (d.length() == 11) return cpfValido(d);
        if (d.length() == 14) return cnpjValido(d);
        return false;
    }

    private static boolean cpfValido(String c) {
        if (c.chars().distinct().count() == 1) return false;
        for (int t = 9; t < 11; t++) {
            int s = 0;
            for (int i = 0; i < t; i++) s += (c.charAt(i) - '0') * (t + 1 - i);
            int dv = (s * 10) % 11 % 10;
            if (dv != c.charAt(t) - '0') return false;
        }
        return true;
    }

    private static boolean cnpjValido(String c) {
        if (c.chars().distinct().count() == 1) return false;
        int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int s = 0;
        for (int i = 0; i < 12; i++) s += (c.charAt(i) - '0') * p1[i];
        int dv1 = s % 11 < 2 ? 0 : 11 - s % 11;
        s = 0;
        for (int i = 0; i < 13; i++) s += (c.charAt(i) - '0') * p2[i];
        int dv2 = s % 11 < 2 ? 0 : 11 - s % 11;
        return dv1 == c.charAt(12) - '0' && dv2 == c.charAt(13) - '0';
    }

    /** Resultado da busca: código e nome do cliente que já tem este documento. */
    public static final class Existente {
        public final int id;
        public final String nome;
        Existente(int id, String nome) { this.id = id; this.nome = nome; }
        @Override public String toString() { return id + " - " + nome; }
    }

    /**
     * Procura na tabela cadastro um cliente com o mesmo CPF/CNPJ (ignorando pontuação e
     * zeros à esquerda). Retorna null se não existir ou se o documento estiver vazio.
     * @param ignorarId id a desconsiderar (o próprio cliente numa alteração); 0 = nenhum
     */
    public static Existente buscar(Connection c, String doc, int ignorarId) throws Exception {
        String k = chave(doc);
        if (k.isEmpty()) return null;
        String pk = chavePrimaria(c);
        String limpo = "REPLACE(REPLACE(REPLACE(REPLACE(COALESCE(cpf_cnpj,''),'.',''),'-',''),'/',''),' ','')";
        try (PreparedStatement ps = c.prepareStatement("SELECT " + pk + ", nome FROM cadastro "
                + "WHERE TRIM(LEADING '0' FROM " + limpo + ") = ?" + (ignorarId > 0 ? " AND " + pk + " <> ?" : "")
                + " ORDER BY " + pk + " LIMIT 1")) {
            ps.setString(1, k);
            if (ignorarId > 0) ps.setInt(2, ignorarId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Existente(rs.getInt(1), rs.getString(2)) : null;
            }
        }
    }

    private static String pkCache;

    public static synchronized String chavePrimaria(Connection c) {
        if (pkCache != null) return pkCache;
        try (ResultSet rs = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, "cadastro")) {
            if (rs.next()) pkCache = rs.getString("COLUMN_NAME");
        } catch (Exception ignored) { }
        if (pkCache == null) pkCache = "id";
        return pkCache;
    }
}
