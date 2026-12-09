package nfse;

import java.math.BigDecimal;
import java.util.Date;

/** NFS-e (padrao nacional) gravada na tabela nfse. */
public class Nfse {
    public static final String PENDENTE = "PENDENTE";
    public static final String AUTORIZADA = "AUTORIZADA";
    public static final String REJEITADA = "REJEITADA";
    public static final String CANCELADA = "CANCELADA";

    public int id;
    /** Pedido (vendas.id) que originou a NFS-e. */
    public long idVenda;
    public int clienteId;
    public String ambiente = "2";
    public String serie = "";
    public long numeroDps;
    public String idDps = "";
    public String chave = "";
    public String numeroNfse = "";
    public String codVerificacao = "";
    public Date dataEmissao;
    public Date dataAutorizacao;
    public BigDecimal valor = BigDecimal.ZERO;
    public String status = PENDENTE;
    public String mensagem = "";
    public String municipio = "";
    public String tomadorDoc = "";
    public String tomadorNome = "";
    public String descricao = "";
    public String xmlDps = "";
    public String xmlNfse = "";
    public Date dataCancelamento;
    public String motivoCancelamento = "";
    /** CNPJ do prestador (so para montar o Id da DPS; nao e gravado). */
    public String prestadorDoc = "";

    public boolean autorizada() { return AUTORIZADA.equals(status); }
}
