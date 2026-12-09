package financeiro;

import java.io.File;

/** 1.34.0 - Dados da empresa para o cabeçalho dos relatórios (configuração fiscal do NewSystem). */
final class Emitente {
    String nome = "", fantasia = "", cnpj = "", ie = "";

    static Emitente carregar() {
        Emitente e = new Emitente();
        try {
            fiscal.ConfigFiscal.carregar();
            e.nome = nv(fiscal.ConfigFiscal.NOME_EMITENTE);
            e.cnpj = nv(fiscal.ConfigFiscal.CNPJ_EMITENTE);
            e.ie = nv(fiscal.ConfigFiscal.IE_EMITENTE);
        } catch (Throwable ignorado) { }
        return e;
    }

    /** Logo do DANFE, se configurado. */
    static File arquivo() {
        try {
            String l = nv(fiscal.ConfigFiscal.LOGO_DANFE);
            if (l.isEmpty()) return null;
            File f = new File(fiscal.ConfigFiscal.pastaAbsoluta(l));
            return f.isFile() ? f : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
