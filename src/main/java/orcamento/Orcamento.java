package orcamento;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Dados de um orçamento (cabeçalho + itens). */
public class Orcamento {

    public static final String ABERTO = "ABERTO";
    public static final String CONVERTIDO = "CONVERTIDO";
    public static final String CANCELADO = "CANCELADO";

    public long id;                 // 0 = ainda não gravado
    public Timestamp data;
    public Date validade;
    public String status = ABERTO;
    public String clienteId = "";   // código do cadastro (opcional)
    public String clienteNome = "";
    public String clienteTelefone = "";
    public String clienteDoc = "";
    public String clienteEmail = "";
    public String usuario = "";
    public String observacoes = "";
    public String autorizadoPor = "";
    public Timestamp dataConversao;
    /** Conversão parcial: Nº do orçamento de origem de onde os itens vieram (0 = orçamento normal). */
    public long origemId;
    public final List<Item> itens = new ArrayList<>();

    /** Este orçamento foi criado a partir de itens selecionados de outro (conversão parcial)? */
    public boolean ehConversaoParcial() { return origemId != 0; }

    /** Algum item já foi faturado ou está em conversão (orçamento com histórico de conversão parcial)? */
    public boolean temHistoricoConversao() {
        for (Item i : itens) if (!Item.LIBERADO.equals(i.situacao)) return true;
        return false;
    }

    /** Total dos itens ainda liberados para conversão. */
    public double totalLiberado() {
        double t = 0;
        for (Item i : itens) if (Item.LIBERADO.equals(i.situacao)) t += i.total();
        return t;
    }

    public double total() {
        double t = 0;
        for (Item i : itens) t += i.total();
        return t;
    }

    public boolean vencido() {
        if (validade == null) return false;
        java.util.Calendar fim = java.util.Calendar.getInstance();
        fim.setTime(validade);
        fim.set(java.util.Calendar.HOUR_OF_DAY, 23);
        fim.set(java.util.Calendar.MINUTE, 59);
        return new Date().after(fim.getTime());
    }

    public static class Item {
        // Situação do item na conversão parcial (calculada ao abrir o orçamento, não é gravada)
        public static final String LIBERADO = "LIBERADO";          // pode ser convertido
        public static final String EM_CONVERSAO = "EM_CONVERSAO";  // está num orçamento de conversão ainda aberto
        public static final String FATURADO = "FATURADO";          // já foi para a venda

        /** Identificador fixo do item (não muda ao salvar). Liga o item ao orçamento de conversão. */
        public String uid = java.util.UUID.randomUUID().toString();
        /** No orçamento de conversão: uid do item no orçamento de origem. */
        public String origemUid;
        /** ID da linha em pre_vendas criada ao converter em venda (0 = não convertido). */
        public int idPreVenda;

        public String situacao = LIBERADO;
        public long convOrcamentoId;     // orçamento de conversão onde o item está / foi faturado
        public String convInfo = "";     // ex.: "NFC-e 123 - 07/11/2026"
        public boolean selecionado;      // marcado na tela para converter

        public boolean liberado() { return LIBERADO.equals(situacao); }

        public int controle;
        public String codigoProduto = "";
        public String descricao = "";
        public String unidade = "UN";
        public double quantidade = 1;
        public double precoTabela;
        public double precoUnitario;
        public double custo;

        public double total() {
            return Math.round(quantidade * precoUnitario * 100.0) / 100.0;
        }

        /** Faixa de preço do item (mesma regra do PDV - visao.ControlePreco). */
        public visao.ControlePreco.Faixa faixa() {
            return visao.ControlePreco.classificar(precoUnitario, precoTabela, custo);
        }

        /** Abaixo do custo: exige a senha de 2 administradores ao salvar. */
        public boolean abaixoDoCusto() { return faixa() == visao.ControlePreco.Faixa.ABAIXO_CUSTO; }

        /** Abaixo do preço de venda (inclui os abaixo do custo): exige senha ao salvar. */
        public boolean abaixoDaTabela() { return faixa() != visao.ControlePreco.Faixa.LIBERADO; }
    }

    /** Produto da base (para a pesquisa). Mesmas regras de preço do PDV. */
    public static class Produto {
        public int controle;
        public String codigoProduto = "";
        public String ean = "";
        public String descricao = "";
        public String unidade = "UN";
        public double precoTabela;   // preço de venda (abaixo dele pede senha)
        public double precoMargem;   // preço margem = valor sugerido (igual ao PDV: preço de venda + 5% se vazio)
        public double custo;
        public double estoque;
        public String textoBusca = "";
        public String descricaoBusca = "";   // descrição sem acentos/minúscula (ordena a pesquisa)
    }
}
