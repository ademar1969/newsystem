package financeiro;

import manufatura.compra.DocumentoCompra;
import manufatura.compra.Fornecedor;
import manufatura.compra.LeitorDocumento;
import manufatura.compra.NotaEntrada;

/** Validacao de CPF, CNPJ, CEP e NCM. */
public final class Documento {

    private Documento() { }

    public static boolean cpfValido(String cpf) {
        String c = Fmt.numeros(cpf);
        if (c.length() != 11 || c.chars().distinct().count() == 1) return false;
        int d1 = 0, d2 = 0;
        for (int i = 0; i < 9; i++) {
            int n = c.charAt(i) - '0';
            d1 += n * (10 - i);
            d2 += n * (11 - i);
        }
        d1 = 11 - d1 % 11;
        if (d1 >= 10) d1 = 0;
        d2 += d1 * 2;
        d2 = 11 - d2 % 11;
        if (d2 >= 10) d2 = 0;
        return d1 == c.charAt(9) - '0' && d2 == c.charAt(10) - '0';
    }

    public static boolean cnpjValido(String cnpj) {
        String c = Fmt.numeros(cnpj);
        if (c.length() != 14 || c.chars().distinct().count() == 1) return false;
        int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int s = 0;
        for (int i = 0; i < 12; i++) s += (c.charAt(i) - '0') * p1[i];
        int d1 = s % 11 < 2 ? 0 : 11 - s % 11;
        s = 0;
        for (int i = 0; i < 13; i++) s += (c.charAt(i) - '0') * p2[i];
        int d2 = s % 11 < 2 ? 0 : 11 - s % 11;
        return d1 == c.charAt(12) - '0' && d2 == c.charAt(13) - '0';
    }

    public static boolean cpfCnpjValido(String doc) {
        String d = Fmt.numeros(doc);
        return d.length() == 11 ? cpfValido(d) : d.length() == 14 && cnpjValido(d);
    }

    public static boolean ncmValido(String ncm) {
        String n = Fmt.numeros(ncm);
        return n.length() == 8 && !n.equals("00000000");
    }

    public static boolean ufValida(String uf) {
        return uf != null && "AC AL AM AP BA CE DF ES GO MA MG MS MT PA PB PE PI PR RJ RN RO RR RS SC SE SP TO"
                .contains(uf.trim().toUpperCase()) && uf.trim().length() == 2;
    }
}
