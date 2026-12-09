package visao;

public class FilialComboItem {
    private String codigo;
    private String nome;
    private String cnpj;

    // Construtor completo (3 parâmetros)
    public FilialComboItem(String codigo, String nome, String cnpj) {
        this.codigo = codigo;
        this.nome = nome;
        this.cnpj = cnpj != null ? cnpj : "";
    }

    // Construtor de compatibilidade (2 parâmetros)
    public FilialComboItem(String codigo, String nome) {
        this(codigo, nome, "");
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNome() {
        return nome;
    }

    public String getCnpj() {
        return cnpj;
    }

    @Override
    public String toString() {
        return codigo + " - " + nome;
    }
}