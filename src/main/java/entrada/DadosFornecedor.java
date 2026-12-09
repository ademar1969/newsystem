package entrada;

/** Dados cadastrais do fornecedor, lidos do XML (emitente) ou digitados na tela. */
public class DadosFornecedor {
    public String cnpj = "";
    public String razaoSocial = "";
    public String fantasia = "";
    public String ie = "";
    public String endereco = "";
    public String numero = "";
    public String complemento = "";
    public String bairro = "";
    public String codMunicipio = "";
    public String cidade = "";
    public String uf = "";
    public String cep = "";
    public String telefone = "";
    public String email = "";
    /** 1 = Simples Nacional, 2 = Simples (excesso de sublimite), 3 = Regime Normal, 4 = MEI. */
    public String crt = "";

    public String descricaoRegime() {
        switch (crt) {
            case "1": return "Simples Nacional";
            case "2": return "Simples Nacional (excesso de sublimite)";
            case "3": return "Regime Normal";
            case "4": return "MEI";
            default: return "";
        }
    }
}
