package fiscal;

import java.util.ArrayList;
import java.util.List;

/** Destinatario da NF-e, lido da tabela cadastro. */
public class DestinatarioNfe {
    public int id;
    public String nome = "";
    public String cpfCnpj = "";
    public String ie = "";            // so para CNPJ (em CPF a coluna rg_ie guarda o RG)
    public String logradouro = "";
    public String numero = "";
    public String complemento = "";
    public String bairro = "";
    public String municipio = "";
    /** Codigo IBGE do municipio (se o cadastro tiver a coluna; senao e procurado pelo nome). */
    public String codigoMunicipio = "";
    public String uf = "";
    public String cep = "";
    public String email = "";
    public String telefone = "";

    /** 1 = contribuinte com IE, 2 = isento, 9 = nao contribuinte. */
    public int indicadorIe() {
        if (cpfCnpj.length() != 14) return 9;
        if ("ISENTO".equalsIgnoreCase(ie.trim())) return 2;
        return ie.replaceAll("[^0-9]", "").length() >= 2 ? 1 : 9;
    }

    /** O que falta no cadastro para emitir NF-e. */
    public List<String> pendencias() {
        List<String> p = new ArrayList<>();
        if (cpfCnpj.length() != 11 && cpfCnpj.length() != 14) p.add("CPF/CNPJ");
        if (nome.trim().length() < 2) p.add("Nome");
        if (logradouro.trim().isEmpty()) p.add("Endereço");
        if (bairro.trim().isEmpty()) p.add("Bairro");
        if (municipio.trim().isEmpty()) p.add("Cidade");
        if (!uf.trim().matches("[A-Za-z]{2}")) p.add("Estado (UF)");
        if (cep.replaceAll("[^0-9]", "").length() != 8) p.add("CEP (8 números)");
        return p;
    }
}
