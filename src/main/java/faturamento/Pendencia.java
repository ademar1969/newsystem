package faturamento;

/** Um problema encontrado no "Verificar Erros". */
public class Pendencia {

    public enum Tipo {
        CLIENTE("Cliente"), PRODUTO("Produto"), PEDIDO("Pedido"), CONFIGURACAO("Configuração"), NOTA("Dados da nota");
        public final String descricao;
        Tipo(String d) { this.descricao = d; }
    }

    public final Tipo tipo;
    /** true = impede a emissao; false = so um aviso. */
    public final boolean erro;
    /** Id do cadastro (cliente) ou produtos.controle (produto). 0 quando nao se aplica. */
    public final int idReferencia;
    public final String referencia;
    public final String mensagem;

    public Pendencia(Tipo tipo, boolean erro, int idReferencia, String referencia, String mensagem) {
        this.tipo = tipo;
        this.erro = erro;
        this.idReferencia = idReferencia;
        this.referencia = referencia == null ? "" : referencia;
        this.mensagem = mensagem;
    }

    public boolean podeCorrigirNoCadastro() {
        return (tipo == Tipo.CLIENTE && idReferencia > 0) || (tipo == Tipo.PRODUTO && idReferencia > 0);
    }
}
