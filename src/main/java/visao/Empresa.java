package visao;

public class Empresa {

    private String cnpj;
    private String inscricaoEstadual;
    private String razaoSocial;
    private String nomeFantasia;
    private String codigoFilial;
    private String nomeFilial;
    private String enderecoCompleto;
    private String email;
    private String ipHostServidor;

    public Empresa() {}

    public Empresa(String cnpj, String inscricaoEstadual, String razaoSocial, String nomeFantasia,
                   String codigoFilial, String nomeFilial, String enderecoCompleto, String email, String ipHostServidor) {
        this.cnpj = cnpj;
        this.inscricaoEstadual = inscricaoEstadual;
        this.razaoSocial = razaoSocial;
        this.nomeFantasia = nomeFantasia;
        this.codigoFilial = codigoFilial;
        this.nomeFilial = nomeFilial;
        this.enderecoCompleto = enderecoCompleto;
        this.email = email;
        this.ipHostServidor = ipHostServidor;
    }

    // Getters e Setters
    public String getCnpj() { return cnpj; }
    public void setCnpj(String cnpj) { this.cnpj = cnpj; }

    public String getInscricaoEstadual() { return inscricaoEstadual; }
    public void setInscricaoEstadual(String inscricaoEstadual) { this.inscricaoEstadual = inscricaoEstadual; }

    public String getRazaoSocial() { return razaoSocial; }
    public void setRazaoSocial(String razaoSocial) { this.razaoSocial = razaoSocial; }

    public String getNomeFantasia() { return nomeFantasia; }
    public void setNomeFantasia(String nomeFantasia) { this.nomeFantasia = nomeFantasia; }

    public String getCodigoFilial() { return codigoFilial; }
    public void setCodigoFilial(String codigoFilial) { this.codigoFilial = codigoFilial; }

    public String getNomeFilial() { return nomeFilial; }
    public void setNomeFilial(String nomeFilial) { this.nomeFilial = nomeFilial; }

    public String getEnderecoCompleto() { return enderecoCompleto; }
    public void setEnderecoCompleto(String enderecoCompleto) { this.enderecoCompleto = enderecoCompleto; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getIpHostServidor() { return ipHostServidor; }
    public void setIpHostServidor(String ipHostServidor) { this.ipHostServidor = ipHostServidor; }
}