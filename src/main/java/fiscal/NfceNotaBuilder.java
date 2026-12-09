package fiscal;

import fiscal.sefaz.NfeXml;
import fiscal.sefaz.NotaFiscal;

import java.math.BigDecimal;
import java.util.List;

/**
 * Monta a NFC-e (modelo 65) do caixa para emissao direta na SEFAZ.
 * Tributacao do emitente.properties: CST/CSOSN do ICMS (CST ou CST_ST com CFOP 5405), PIS_CST e COFINS_CST.
 */
public class NfceNotaBuilder {

    public NotaFiscal montar(int numero, String cpfCnpj, String nomeCliente, List<ItemNfce> itens,
                             String codigoPagamento, BigDecimal total) {
        NotaFiscal n = new NotaFiscal();
        n.modelo = "65";
        n.serie = ConfigFiscal.SERIE;
        n.numero = numero;
        n.codigoNumerico = NfeXml.codigoNumerico(numero);
        n.dataEmissao = NfeXml.agora();
        n.naturezaOperacao = "VENDA DE MERCADORIA";
        n.consumidorFinal = 1;
        n.indicadorPresenca = 1;

        String doc = ConfigFiscal.somenteNumeros(cpfCnpj);
        if (!doc.isEmpty()) {
            NotaFiscal.Destinatario d = new NotaFiscal.Destinatario();
            d.cpfCnpj = doc;
            d.nome = nomeCliente == null ? "" : nomeCliente.trim();
            d.indicadorIe = 9;
            n.destinatario = d;
        }

        // 1.31.4: itens sem valor (brinde / bonificado / troca / consignado) vao nas observacoes, nao como item
        String semValor = ItemEspecial.observacao(itens);
        if (!semValor.isEmpty()) n.informacoesComplementares = semValor;
        for (ItemNfce it : itens) {
            if (ItemEspecial.especial(it.tipoEspecial)) continue;
            String cfop = it.cfop == null || it.cfop.isEmpty() ? ConfigFiscal.CFOP_PADRAO : it.cfop;
            NotaFiscal.Item i = item(it.codigoNota(), it.descricao, it.ncm, cfop, it.unidade,
                    it.quantidade, it.valorUnitario, it.valorTotal);
            i.idProduto = it.idProduto;   // o controle continua sendo a chave interna (ST retido etc.)
            n.itens.add(i);
        }
        n.pagamentos.add(new NotaFiscal.Pagamento(0, codigoPagamento, "", total));
        return n;
    }

    /** Item com a tributacao padrao do emitente (ST quando CFOP 5405/6404). */
    public static NotaFiscal.Item item(String codigo, String descricao, String ncm, String cfop, String unidade,
                                       BigDecimal quantidade, BigDecimal unitario, BigDecimal total) {
        boolean st = "5405".equals(cfop) || "6404".equals(cfop);
        NotaFiscal.Item i = new NotaFiscal.Item();
        i.codigo = codigo;
        i.descricao = descricao == null ? "" : descricao.trim();
        i.ncm = ncm;
        i.cfop = cfop;
        if (st) i.cest = ConfigFiscal.CEST_PADRAO;
        i.unidade = unidade;
        i.quantidade = quantidade;
        i.valorUnitario = unitario;
        i.valorTotal = total;
        i.cstIcms = st ? ConfigFiscal.CST_ICMS_ST : ConfigFiscal.CST_ICMS;
        i.origem = ConfigFiscal.ORIGEM;
        i.aliquotaIcms = ConfigFiscal.ALIQ_ICMS;
        i.cstPis = ConfigFiscal.PIS_CST;
        i.cstCofins = ConfigFiscal.COFINS_CST;
        return i;
    }

    /** Codigo da forma de pagamento da SEFAZ (tPag). */
    public static String codigoPagamento(String formaTela) {
        if (formaTela == null) return "01";
        switch (formaTela.trim().toUpperCase()) {
            case "PIX": return "17";
            case "CARTAO DEBITO": return "04";
            case "CARTAO CREDITO": return "03";
            case "CREDIARIO": return "05";
            default: return "01";
        }
    }
}
