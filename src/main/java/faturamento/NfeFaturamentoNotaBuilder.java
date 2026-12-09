package faturamento;

import fiscal.ConfigFiscal;
import fiscal.DestinatarioNfe;
import fiscal.NfceNotaBuilder;
import fiscal.NfeNotaBuilder;
import fiscal.sefaz.NfeXml;
import fiscal.sefaz.NotaFiscal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NF-e (modelo 55) do Modulo Faturamento para emissao direta na SEFAZ
 * (mesmos campos da NF-e do caixa + Transporte completo, Cobranca/Parcelas e natureza/CFOP escolhidos).
 */
public class NfeFaturamentoNotaBuilder {

    /**
     * Itens que vao para a nota e acerta unitario x total.
     * Agrupar (opcional) junta produto + preco + unidade + observacao iguais SOMENTE de pedidos DIFERENTES:
     * o mesmo produto lancado duas vezes no MESMO pedido (ex.: 10 chopp + 1 chopp em comodato) continua
     * em linhas separadas na nota.
     */
    public static List<ItemFat> itensDaNota(List<ItemFat> itens, boolean agrupar) {
        List<ItemFat> saida = new ArrayList<>();
        if (!agrupar) {
            for (ItemFat it : itens) saida.add(it.copia());
        } else {
            Map<String, List<ItemFat>> mapa = new LinkedHashMap<>();
            Map<ItemFat, java.util.Set<Long>> pedidosDaLinha = new java.util.IdentityHashMap<>();
            for (ItemFat it : itens) {
                String chave = (it.produtoCadastrado ? "P" + it.idProduto : "C" + it.codigoProduto) + "|"
                        + it.valorUnitario.setScale(4, RoundingMode.HALF_UP).toPlainString() + "|" + it.unidade
                        + "|" + (it.observacao == null ? "" : it.observacao.trim().toUpperCase());   // obs diferente = linha separada
                List<ItemFat> linhas = mapa.computeIfAbsent(chave, k -> new ArrayList<>());
                ItemFat ja = null;
                for (ItemFat l : linhas) {
                    if (!pedidosDaLinha.get(l).contains(it.idVenda)) { ja = l; break; }   // linha ainda sem este pedido
                }
                if (ja == null) {
                    ItemFat c = it.copia();
                    linhas.add(c);
                    saida.add(c);
                    java.util.Set<Long> s = new java.util.HashSet<>();
                    s.add(it.idVenda);
                    pedidosDaLinha.put(c, s);
                } else {
                    ja.quantidade = ja.quantidade.add(it.quantidade);
                    ja.valorTotal = ja.valorTotal.add(it.valorTotal);
                    pedidosDaLinha.get(ja).add(it.idVenda);
                    ja.idVenda = 0;   // juntou pedidos diferentes: sem "PEDIDO n" no item (a nota tem "PEDIDOS: ...")
                }
            }
        }
        for (ItemFat it : saida) {
            if (it.quantidade.signum() > 0) {
                BigDecimal calc = it.quantidade.multiply(it.valorUnitario).setScale(2, RoundingMode.HALF_UP);
                if (calc.subtract(it.valorTotal).abs().compareTo(new BigDecimal("0.01")) > 0) {
                    it.valorUnitario = it.valorTotal.divide(it.quantidade, 4, RoundingMode.HALF_UP);
                }
            }
        }
        return saida;
    }

    public static BigDecimal total(List<ItemFat> itens) {
        BigDecimal t = BigDecimal.ZERO;
        for (ItemFat it : itens) t = t.add(it.valorTotal);
        return t.setScale(2, RoundingMode.HALF_UP);
    }

    /** NF-e do Faturamento (destinatario, itens, CFOP/natureza, transporte, cobranca e pagamento escolhidos). */
    public NotaFiscal montar(int numero, DestinatarioNfe d, List<ItemFat> itensNota, DadosNotaFat dados, List<Long> pedidos) {
        String cfop = dados.cfop.replaceAll("[^0-9]", "");
        BigDecimal total = total(itensNota);

        NotaFiscal n = new NotaFiscal();
        n.modelo = "55";
        n.serie = ConfigFiscal.SERIE_NFE;
        n.numero = numero;
        n.codigoNumerico = NfeXml.codigoNumerico(numero);
        n.dataEmissao = NfeXml.agora();
        n.dataSaida = n.dataEmissao;
        n.naturezaOperacao = dados.naturezaOperacao.trim().toUpperCase();
        n.consumidorFinal = dados.consumidorFinal ? 1 : 0;
        n.indicadorPresenca = dados.indicadorPresenca;
        n.destinatario = NfeNotaBuilder.destinatario(d);
        n.informacoesComplementares = observacaoCompleta(dados, pedidos);
        n.informacoesFisco = dados.observacaoFisco == null ? "" : dados.observacaoFisco.trim();

        for (ItemFat it : itensNota) {
            NotaFiscal.Item i = NfceNotaBuilder.item(it.codigoNota(), it.descricao, it.ncm, cfop, it.unidade,
                    it.quantidade, it.valorUnitario, it.valorTotal);
            // informacao adicional do item (infAdProd): observacao escolhida (ex.: CONSIGNADO) + pedido
            String obsItem = it.observacao == null ? "" : it.observacao.trim().toUpperCase();
            String ped = it.idVenda > 0 ? "PEDIDO " + it.idVenda : "";
            String inf = (obsItem + (!obsItem.isEmpty() && !ped.isEmpty() ? " - " : "") + ped).trim();
            if (!inf.isEmpty()) i.informacaoAdicional = inf;
            if (it.produtoCadastrado) i.idProduto = it.idProduto;
            n.itens.add(i);
        }

        // Transporte
        n.modalidadeFrete = dados.modalidadeFrete;
        if (dados.modalidadeFrete != 9) {
            if (dados.temTransportadora()) {
                NotaFiscal.Transportadora t = new NotaFiscal.Transportadora();
                t.nome = dados.transpNome.trim().toUpperCase();
                t.cpfCnpj = dados.transpCnpjCpf;
                t.ie = dados.transpIe;
                t.endereco = dados.transpEndereco.trim().toUpperCase();
                t.municipio = dados.transpMunicipio.trim().toUpperCase();
                t.uf = dados.transpUf;
                n.transportadora = t;
            }
            n.veiculoPlaca = dados.veiculoPlaca;
            n.veiculoUf = dados.veiculoUf;
        }
        if (dados.temVolumes()) {
            NotaFiscal.Volume v = new NotaFiscal.Volume();
            v.quantidade = dados.volumesQuantidade;
            v.especie = dados.volumesEspecie.trim().toUpperCase();
            v.marca = dados.volumesMarca.trim().toUpperCase();
            v.pesoBruto = dados.pesoBruto;
            v.pesoLiquido = dados.pesoLiquido;
            n.volumes.add(v);
        }

        // Cobranca (fatura e duplicatas)
        if (dados.indicadorPagamento == 1 && !dados.parcelas.isEmpty()) {
            n.faturaNumero = String.valueOf(numero);
            for (int i = 0; i < dados.parcelas.size(); i++) {
                DadosNotaFat.Parcela p = dados.parcelas.get(i);
                n.duplicatas.add(new NotaFiscal.Duplicata(String.format("%03d", i + 1), p.vencimento, p.valor));
            }
        }

        // Pagamento
        n.pagamentos.add(new NotaFiscal.Pagamento(dados.indicadorPagamento, dados.formaPagamento,
                "99".equals(dados.formaPagamento) ? dados.descricaoCondicao : "",
                "90".equals(dados.formaPagamento) ? BigDecimal.ZERO : total));
        return n;
    }

    static String observacaoCompleta(DadosNotaFat dados, List<Long> pedidos) {
        StringBuilder sb = new StringBuilder(dados.observacao == null ? "" : dados.observacao.trim());
        String ref = referenciaPedidos(pedidos);
        if (!ref.isEmpty() && sb.indexOf(ref) < 0) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(ref);
        }
        return sb.toString().replace("\r", " ").replace("\n", " ");
    }

    public static String referenciaPedidos(List<Long> pedidos) {
        if (pedidos == null || pedidos.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(pedidos.size() == 1 ? "PEDIDO: " : "PEDIDOS: ");
        for (int i = 0; i < pedidos.size(); i++) sb.append(i > 0 ? ", " : "").append(pedidos.get(i));
        return sb.toString();
    }
}
