package manufatura.compra;

/** Copiado do VendasNFe (1.34.0 - Manufatura: entrada de insumo por XML, PDF ou cupom).
 *
 * Fornecedor (cadastro FN01). Identificado pelo CPF/CNPJ (pode ficar sem documento: cupom sem CNPJ legivel). */
public class Fornecedor {
    public int id;
    public String cpfCnpj = "";
    public String nome = "";
    public String fantasia = "";
    public String ie = "";
    public String telefone = "";
    public String email = "";
    public String cep = "";
    public String logradouro = "";
    public String numero = "";
    public String bairro = "";
    public String municipio = "";
    public String uf = "";
    public String observacao = "";
    public boolean ativo = true;

    @Override
    public String toString() { return nome; }
}
