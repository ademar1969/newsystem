package financeiro;

import entrada.DadosFornecedor;
import entrada.FornecedorRepository;
import manufatura.compra.Fornecedor;

import java.sql.Connection;

/**
 * 1.34.0 - FI04: fornecedores das despesas no cadastro de fornecedores do NewSystem (o mesmo da Entrada de NF-e).
 * Substitui o FornecedorDAO do VendasNFe, que tinha tabela própria.
 */
public class FornecedorDAO {

    /** O cadastro do NewSystem já existe: nada a criar. */
    public static void garantirEstrutura(Connection c) { }

    /** Fornecedor pelo CPF/CNPJ (null = não cadastrado). */
    public Fornecedor porDocumento(String doc) throws Exception {
        String d = doc == null ? "" : doc.replaceAll("\\D", "");
        if (d.length() != 11 && d.length() != 14) return null;
        DadosFornecedor x = new FornecedorRepository().carregar(d);
        if (x == null) return null;
        Fornecedor f = new Fornecedor();
        f.cpfCnpj = d;
        f.nome = nv(x.razaoSocial);
        f.fantasia = nv(x.fantasia);
        f.ie = nv(x.ie);
        f.telefone = nv(x.telefone);
        f.email = nv(x.email);
        f.cep = nv(x.cep);
        f.logradouro = nv(x.endereco);
        f.numero = nv(x.numero);
        f.bairro = nv(x.bairro);
        f.municipio = nv(x.cidade);
        f.uf = nv(x.uf);
        return f;
    }

    /**
     * Cadastra o fornecedor do documento se ainda não existir (cupom sem CNPJ legível: não cadastra).
     * Devolve 0: o cadastro do NewSystem é identificado pelo CNPJ, que fica gravado na despesa.
     */
    public static int gravarNaConexao(Connection c, Fornecedor f) throws Exception {
        String d = f == null || f.cpfCnpj == null ? "" : f.cpfCnpj.replaceAll("\\D", "");
        if (d.length() != 11 && d.length() != 14 || nv(f.nome).trim().isEmpty()) return 0;
        FornecedorRepository repo = new FornecedorRepository();
        if (repo.carregar(d) != null) return 0;
        DadosFornecedor x = new DadosFornecedor();
        x.cnpj = d;
        x.razaoSocial = corta(f.nome, 120).toUpperCase();
        x.fantasia = corta(f.fantasia, 120);
        x.ie = nv(f.ie);
        x.endereco = nv(f.logradouro);
        x.numero = nv(f.numero);
        x.bairro = nv(f.bairro);
        x.cidade = nv(f.municipio);
        x.uf = nv(f.uf);
        x.cep = nv(f.cep);
        x.telefone = nv(f.telefone);
        x.email = nv(f.email);
        try {
            repo.cadastrar(x);
        } catch (Exception e) {
            System.out.println("[FI04] fornecedor " + d + " não cadastrado: " + e.getMessage());
        }
        return 0;
    }

    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        s = nv(s).trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
