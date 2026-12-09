package faturamento;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Dados escolhidos na tela "Dados da Nota" (CFOP, condicao, transportadora, observacao). */
public class DadosNotaFat {

    // ---- Operacao ----
    public String cfop = "5102";
    public String naturezaOperacao = "VENDA DE MERCADORIA";
    public boolean consumidorFinal = true;
    /** 1 = presencial, 9 = nao presencial (outros), 2 = internet, 3 = teleatendimento. */
    public int indicadorPresenca = 1;

    // ---- Condicao de pagamento ----
    /** 0 = a vista, 1 = a prazo. */
    public int indicadorPagamento = 1;
    /** tPag da SEFAZ: 01 dinheiro, 05 crediario loja, 14 duplicata, 15 boleto, 17 PIX, 90 sem pagamento... */
    public String formaPagamento = "05";
    public String descricaoCondicao = "CREDIARIO";
    public final List<Parcela> parcelas = new ArrayList<>();

    // ---- Transporte ----
    /** 0 CIF (emitente), 1 FOB (destinatario), 2 terceiros, 3 proprio remetente, 4 proprio destinatario, 9 sem frete. */
    public int modalidadeFrete = 9;
    public String transpNome = "";
    public String transpCnpjCpf = "";
    public String transpIe = "";
    public String transpEndereco = "";
    public String transpMunicipio = "";
    public String transpUf = "";
    public String veiculoPlaca = "";
    public String veiculoUf = "";
    public int volumesQuantidade = 0;
    public String volumesEspecie = "";
    public String volumesMarca = "";
    public BigDecimal pesoBruto = BigDecimal.ZERO;
    public BigDecimal pesoLiquido = BigDecimal.ZERO;

    // ---- Mensagens ----
    public String observacao = "";
    public String observacaoFisco = "";

    // ---- Itens ----
    public boolean agruparItensIguais = true;

    public static class Parcela {
        public LocalDate vencimento;
        public BigDecimal valor;
        public Parcela(LocalDate v, BigDecimal valor) { this.vencimento = v; this.valor = valor; }
    }

    public boolean temTransportadora() {
        return !transpNome.trim().isEmpty() || !transpCnpjCpf.trim().isEmpty();
    }

    public boolean temVolumes() {
        return volumesQuantidade > 0 || pesoBruto.signum() > 0 || pesoLiquido.signum() > 0 || !volumesEspecie.trim().isEmpty();
    }

    /** Divide o total em parcelas iguais (a diferenca de centavos vai na ultima). */
    public void gerarParcelas(BigDecimal total, int quantidade, LocalDate primeiroVencimento, int intervaloDias) {
        parcelas.clear();
        if (quantidade <= 0 || total == null || total.signum() <= 0) return;
        BigDecimal valor = total.divide(BigDecimal.valueOf(quantidade), 2, java.math.RoundingMode.DOWN);
        BigDecimal acumulado = BigDecimal.ZERO;
        for (int i = 0; i < quantidade; i++) {
            BigDecimal v = i == quantidade - 1 ? total.subtract(acumulado) : valor;
            acumulado = acumulado.add(v);
            parcelas.add(new Parcela(primeiroVencimento.plusDays((long) intervaloDias * i), v));
        }
    }

    public BigDecimal totalParcelas() {
        BigDecimal t = BigDecimal.ZERO;
        for (Parcela p : parcelas) t = t.add(p.valor);
        return t;
    }
}
