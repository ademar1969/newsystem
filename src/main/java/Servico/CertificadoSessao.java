package servico;

/**
 * Certificado A1 carregado UMA vez por sessão do sistema e compartilhado entre os módulos
 * (Entrada de NF-e e Notas da SEFAZ).
 *
 * Segurança:
 *  - a senha do certificado NUNCA é gravada em disco nem no banco: fica só na memória
 *    enquanto o sistema estiver aberto;
 *  - o caminho do .pfx é lembrado (Preferences do usuário do Windows), a senha não;
 *  - "descarregar()" apaga o certificado da memória (ex.: ao sair do módulo, se desejado).
 */
public final class CertificadoSessao {

    private static CertificadoA1Service certificado = new CertificadoA1Service();
    private static String caminho = "";

    private CertificadoSessao() { }

    public static synchronized CertificadoA1Service get() {
        return certificado;
    }

    /** true se o certificado deste arquivo já está carregado (não precisa pedir a senha de novo). */
    public static synchronized boolean carregadoDe(String arquivo) {
        return certificado.isCarregado() && caminho.equals(arquivo == null ? "" : arquivo.trim());
    }

    public static synchronized boolean isCarregado() {
        return certificado.isCarregado();
    }

    public static synchronized String getCaminho() {
        return caminho;
    }

    /**
     * Abre o .pfx. Se falhar (senha errada, vencido), o certificado anterior é descartado.
     * O array da senha é zerado depois do uso.
     */
    public static synchronized void carregar(String arquivo, char[] senha) throws Exception {
        CertificadoA1Service novo = new CertificadoA1Service();
        try {
            novo.carregarCertificadoA1(arquivo, new String(senha));
            certificado = novo;
            caminho = arquivo.trim();
        } catch (Exception e) {
            descarregar();
            throw e;
        } finally {
            java.util.Arrays.fill(senha, '\0');
        }
    }

    /** Remove o certificado da memória. */
    public static synchronized void descarregar() {
        certificado = new CertificadoA1Service();
        caminho = "";
    }

    /** 8 primeiros dígitos do CNPJ (raiz): a SEFAZ aceita consultar filiais com o certificado da matriz. */
    public static String raizCnpj(String cnpj) {
        String c = cnpj == null ? "" : cnpj.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        return c.length() >= 8 ? c.substring(0, 8) : c;
    }
}
