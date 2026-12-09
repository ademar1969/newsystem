package fiscal;

import fiscal.sefaz.MunicipioIbge;
import fiscal.sefaz.NfeXml;
import fiscal.sefaz.NotaFiscal;

import java.math.BigDecimal;
import java.util.List;

/** Monta a NF-e (modelo 55) do caixa para emissao direta na SEFAZ. */
public class NfeNotaBuilder {

    /** 1.11.0: natureza escolhida (app do celular). Vazio = "VENDA DE MERCADORIA". */
    public String naturezaOperacao = "";

    public NotaFiscal montar(int numero, DestinatarioNfe d, List<ItemNfce> itens, String cfop,
                             String codigoPagamento, BigDecimal total, String observacao) {
        NotaFiscal n = new NotaFiscal();
        n.modelo = "55";
        n.serie = ConfigFiscal.SERIE_NFE;
        n.numero = numero;
        n.codigoNumerico = NfeXml.codigoNumerico(numero);
        n.dataEmissao = NfeXml.agora();
        n.dataSaida = n.dataEmissao;
        n.naturezaOperacao = naturezaOperacao == null || naturezaOperacao.trim().isEmpty()
                ? "VENDA DE MERCADORIA" : naturezaOperacao.trim().toUpperCase();
        n.consumidorFinal = 1;
        n.indicadorPresenca = 1;
        n.destinatario = destinatario(d);
        n.modalidadeFrete = ConfigFiscal.MODALIDADE_FRETE_NFE;
        // 1.31.4: itens sem valor (brinde / bonificado / troca / consignado) vao nas observacoes, nao como item
        n.informacoesComplementares = ItemEspecial.juntarObservacao(observacao, itens);

        for (ItemNfce it : itens) {
            if (ItemEspecial.especial(it.tipoEspecial)) continue;
            NotaFiscal.Item i = NfceNotaBuilder.item(it.codigoNota(), it.descricao, it.ncm, cfop, it.unidade,
                    it.quantidade, it.valorUnitario, it.valorTotal);
            i.idProduto = it.idProduto;
            if (it.informacaoAdicional != null && !it.informacaoAdicional.trim().isEmpty())
                i.informacaoAdicional = it.informacaoAdicional.trim().toUpperCase();
            n.itens.add(i);
        }
        // 1.30.0: crediario sai com fatura / duplicatas. Sem vencimento informado: vence no dia da emissao.
        int indicador = 0;
        if ("05".equals(codigoPagamento)) {
            java.time.LocalDate hoje = n.dataEmissao.toLocalDate();
            List<java.time.LocalDate> venc = new java.util.ArrayList<>();
            if (vencimentos != null) for (java.time.LocalDate dv : vencimentos) if (dv != null) venc.add(dv.isBefore(hoje) ? hoje : dv);
            if (venc.isEmpty()) venc.add(hoje);
            java.util.Collections.sort(venc);
            BigDecimal parte = total.divide(BigDecimal.valueOf(venc.size()), 2, java.math.RoundingMode.DOWN);
            BigDecimal soma = BigDecimal.ZERO;
            n.faturaNumero = String.valueOf(numero);
            for (int i = 0; i < venc.size(); i++) {
                BigDecimal v = i == venc.size() - 1 ? total.subtract(soma) : parte;   // centavos na ultima
                soma = soma.add(v);
                n.duplicatas.add(new NotaFiscal.Duplicata(String.format("%03d", i + 1), venc.get(i), v));
            }
            // 1.31.2: crediario e sempre A PRAZO (indPag=1), mesmo vencendo no dia (igual ao Faturamento).
            // Com indPag=0 e a fatura/duplicata a SEFAZ rejeita: 853 - dados de cobranca para pagamento a vista.
            // 1.31.5: uma parcela vencendo no dia da emissao tambem da 853 -> o NfeXml omite o grupo cobr nesse caso.
            indicador = 1;
        }
        n.pagamentos.add(new NotaFiscal.Pagamento(indicador, codigoPagamento, "", total));
        return n;
    }

    /** 1.30.0: vencimentos das parcelas do crediario (vazio/null = uma parcela no dia da emissao). */
    public List<java.time.LocalDate> vencimentos = null;

    /** Destinatario do cadastro -> destinatario da nota (procura o codigo IBGE pelo nome da cidade). */
    public static NotaFiscal.Destinatario destinatario(DestinatarioNfe d) {
        NotaFiscal.Destinatario x = new NotaFiscal.Destinatario();
        x.cpfCnpj = ConfigFiscal.somenteNumeros(d.cpfCnpj);
        x.nome = d.nome.trim();
        x.indicadorIe = d.indicadorIe();
        x.ie = d.ie;
        x.email = d.email;
        x.telefone = d.telefone;
        x.logradouro = d.logradouro;
        x.numero = d.numero;
        x.complemento = d.complemento;
        x.bairro = d.bairro;
        x.municipio = d.municipio.trim();
        x.uf = d.uf.trim().toUpperCase();
        x.cep = d.cep;
        x.codigoMunicipio = d.codigoMunicipio != null && d.codigoMunicipio.matches("\\d{7}")
                ? d.codigoMunicipio : MunicipioIbge.codigo(d.municipio, d.uf);
        return x;
    }
}
