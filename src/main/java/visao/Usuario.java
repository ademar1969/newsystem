package visao;

public class Usuario {

    private int id;
    private String nome;
    private String senha;
    private String cnpjEmpresa;
    private String codigoFilial;
    private int perfilAcesso; // 1-Geral, 2-Vendas, 3-Relatório, 4-Operação
    private boolean ativo;

    public Usuario() {
        this.ativo = true;
    }

    public Usuario(int id, String nome, String senha, String cnpjEmpresa, String codigoFilial, int perfilAcesso, boolean ativo) {
        this.id = id;
        this.nome = nome;
        this.senha = senha;
        this.cnpjEmpresa = cnpjEmpresa;
        this.codigoFilial = codigoFilial;
        this.perfilAcesso = perfilAcesso;
        this.ativo = ativo;
    }

    // Getters e Setters
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }

    public String getSenha() { return senha; }
    public void setSenha(String senha) { this.senha = senha; }

    public String getCnpjEmpresa() { return cnpjEmpresa; }
    public void setCnpjEmpresa(String cnpjEmpresa) { this.cnpjEmpresa = cnpjEmpresa; }

    public String getCodigoFilial() { return codigoFilial; }
    public void setCodigoFilial(String codigoFilial) { this.codigoFilial = codigoFilial; }

    public int getPerfilAcesso() { return perfilAcesso; }
    public void setPerfilAcesso(int perfilAcesso) { this.perfilAcesso = perfilAcesso; }

    public boolean isAtivo() { return ativo; }
    public void setAtivo(boolean ativo) { this.ativo = ativo; }

    public String getNomePerfil() {
        switch (perfilAcesso) {
            case 1: return "1 - Geral";
            case 2: return "2 - Vendas";
            case 3: return "3 - Relatório";
            case 4: return "4 - Operação";
            default: return "Indefinido";
        }
    }
}