package visao;

public class EmpresaModel {
    private String cnpj;
    private String ie;
    private String razaoSocial;
    private String nomeFantasia;
    private String codFilial;
    private String nomeFilial;
    private String logradouro;
    private String bairro;
    private String uf;
    private String cep;
    private String email;
    private String ipHost;

    // 1. Construtor Vazio
    public EmpresaModel() {}

    // 2. Construtor Completo (12 Parâmetros)
    public EmpresaModel(String cnpj, String ie, String razaoSocial, String nomeFantasia,
                        String codFilial, String nomeFilial, String logradouro,
                        String bairro, String uf, String cep, String email, String ipHost) {
        this.cnpj = cnpj;
        this.ie = ie;
        this.razaoSocial = razaoSocial;
        this.nomeFantasia = nomeFantasia;
        this.codFilial = codFilial;
        this.nomeFilial = nomeFilial;
        this.logradouro = logradouro;
        this.bairro = bairro;
        this.uf = uf;
        this.cep = cep;
        this.email = email;
        this.ipHost = ipHost;
    }

    // 3. Construtor Legado (9 Parâmetros) - Resolve o erro de compatibilidade
    public EmpresaModel(String cnpj, String ie, String razaoSocial, String nomeFantasia,
                        String codFilial, String nomeFilial, String logradouro, String email, String ipHost) {
        this(cnpj, ie, razaoSocial, nomeFantasia, codFilial, nomeFilial, logradouro, "", "", "", email, ipHost);
    }

    // --- GETTERS (Com proteção contra null) ---
    public String getCnpj() { return cnpj != null ? cnpj : ""; }
    public String getIe() { return ie != null ? ie : ""; }
    public String getRazaoSocial() { return razaoSocial != null ? razaoSocial : ""; }
    public String getNomeFantasia() { return nomeFantasia != null ? nomeFantasia : ""; }
    public String getCodFilial() { return codFilial != null ? codFilial : ""; }
    public String getNomeFilial() { return nomeFilial != null ? nomeFilial : ""; }
    public String getLogradouro() { return logradouro != null ? logradouro : ""; }
    public String getBairro() { return bairro != null ? bairro : ""; }
    public String getUf() { return uf; }
    public String getCep() { return cep != null ? cep : ""; }
    public String getEmail() { return email != null ? email : ""; }
    public String getIpHost() { return ipHost != null ? ipHost : "127.0.0.1"; }

    // --- SETTERS ---
    public void setCnpj(String cnpj) { this.cnpj = cnpj; }
    public void setIe(String ie) { this.ie = ie; }
    public void setRazaoSocial(String razaoSocial) { this.razaoSocial = razaoSocial; }
    public void setNomeFantasia(String nomeFantasia) { this.nomeFantasia = nomeFantasia; }
    public void setCodFilial(String codFilial) { this.codFilial = codFilial; }
    public void setNomeFilial(String nomeFilial) { this.nomeFilial = nomeFilial; }
    public void setLogradouro(String logradouro) { this.logradouro = logradouro; }
    public void setBairro(String bairro) { this.bairro = bairro; }
    public void setUf(String uf) { this.uf = uf; }
    public void setCep(String cep) { this.cep = cep; }
    public void setEmail(String email) { this.email = email; }
    public void setIpHost(String ipHost) { this.ipHost = ipHost; }

    // --- ALIASES DE COMPATIBILIDADE ---
    public String getInscricaoEstadual() { return getIe(); }
    public String getRazasocial() { return getRazaoSocial(); }
    public String getCodigoFilial() { return getCodFilial(); }
    public String getEndereco() { return getLogradouro(); }
    public String getIpHostServidor() { return getIpHost(); }
}