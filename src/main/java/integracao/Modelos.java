package integracao;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/** Classes de dados do Modulo Integracao. */
public final class Modelos {

    private Modelos() { }

    /** Produto do MySQL desta filial. */
    public static class ProdutoLocal {
        public int controle;
        public String chave = "";
        public String codigoProduto = "";
        public String ean = "";
        public String descricao = "";
        public String unidade = "UN";
        public String ncm = "";
        public String cfop = "";
        public String grupo = "";
        public BigDecimal preco = BigDecimal.ZERO;
        public BigDecimal custo = BigDecimal.ZERO;
        /** Preco com margem e margem (null se a coluna nao existir na tabela produtos). */
        public BigDecimal precoMargem;
        public BigDecimal margem;
        public BigDecimal saldo = BigDecimal.ZERO;
        public BigDecimal estoqueMinimo = BigDecimal.ZERO;
        /** 1.9.7: produto ativo (inativo não aparece para vender). */
        public boolean ativo = true;
        // dados da outra filial (vindos do integrador)
        public boolean existeNoDestino;
        public BigDecimal saldoDestino;
    }

    /** Produto do cadastro integrado (MSSQL INT_PRODUTO). */
    public static class ProdutoIntegrado {
        public String chave = "", codigoProduto = "", ean = "", descricao = "", unidade = "", ncm = "", cfop = "", grupo = "";
        public BigDecimal preco = BigDecimal.ZERO, custo = BigDecimal.ZERO;
        /** 1.9.7: ativo/inativo vindo da nuvem (null = servidor antigo, não informou). */
        public Boolean ativo;
    }

    public static class Filial {
        public int codigo;
        public String nome = "";
        public Timestamp sincProdutos, sincEstoque, sincFaturamento;
        @Override public String toString() { return codigo + " - " + nome; }
    }

    public static class ItemTransferencia {
        public int idItem;
        public String chave = "";
        public String descricao = "";
        public String unidade = "";
        public BigDecimal qtdEnviada = BigDecimal.ZERO;
        public BigDecimal qtdRecebida;
        public BigDecimal custoUnitario = BigDecimal.ZERO;
        public boolean produtoNovoDestino;
        // so na tela de envio
        public int controleLocal;
        public BigDecimal saldoLocal = BigDecimal.ZERO;
    }

    public static class Transferencia {
        public int id;
        public String tipo = "TRANSFERENCIA";
        public int filialOrigem, filialDestino;
        public String nomeOrigem = "", nomeDestino = "";
        public String status = "";
        public int qtdItens;
        public BigDecimal valorTotal = BigDecimal.ZERO;
        public String observacao = "", usuarioEnvio = "", usuarioRecebimento = "", obsRecebimento = "";
        public Timestamp dataCriacao, dataEnvio, dataRecebimento;
        public final List<ItemTransferencia> itens = new ArrayList<>();
    }

    public static class Movimento {
        public Timestamp data;
        public int filial;
        public String chave = "", descricao = "", tipo = "", usuario = "", observacao = "";
        public BigDecimal quantidade = BigDecimal.ZERO, saldoAnterior, saldoPosterior;
        public Integer idTransferencia;
    }

    public static class FaturamentoDia {
        public int filial;
        public String nomeFilial = "";
        public java.sql.Date data;
        public int qtdVendas, qtdNfce, qtdNfe;
        public BigDecimal total = BigDecimal.ZERO, aVista = BigDecimal.ZERO, crediario = BigDecimal.ZERO,
                ticket = BigDecimal.ZERO, recebidoCrediario = BigDecimal.ZERO, valorNfce = BigDecimal.ZERO, valorNfe = BigDecimal.ZERO;
        /** Caixa do dia: abertura (troco) somada dos caixas abertos no dia, fechamento informado e operadores. */
        public BigDecimal abertura = BigDecimal.ZERO, fechamento = BigDecimal.ZERO;
        public String operadores = "";
        /** Pedidos cancelados e notas canceladas do dia (so informativo, nao somam no total). */
        public int qtdCancelados, qtdNotasCanceladas;
        public BigDecimal valorCancelados = BigDecimal.ZERO, valorNotasCanceladas = BigDecimal.ZERO;
    }

    /** 1.33.0: inventario feito no Painel de Gestao (nuvem) para esta filial aplicar. */
    public static class Inventario {
        public int id, filial;
        public String descricao = "", status = "", usuario = "";
        public final List<ItemInventario> itens = new ArrayList<>();
    }

    public static class ItemInventario {
        public int idItem;
        public String chave = "", descricao = "", unidade = "";
        public BigDecimal contagem = BigDecimal.ZERO;
        /** Preenchidos ao aplicar (null = produto nao ajustado). */
        public BigDecimal saldoAnterior, saldoPosterior;
        public String resultado = "";
    }

    static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    static String nv(String s) { return s == null ? "" : s.trim(); }

    static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
