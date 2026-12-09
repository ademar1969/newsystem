package fiscal;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Dados para imprimir o DANFE NFC-e (1a via na emissao, 2a via na reimpressao). */
public class CupomNfce {

    public static class Item {
        public String codigo = "";
        public String descricao = "";
        public String unidade = "UN";
        public BigDecimal quantidade = BigDecimal.ZERO;
        public BigDecimal valorUnitario = BigDecimal.ZERO;
        public BigDecimal valorTotal = BigDecimal.ZERO;   // bruto (quantidade x preco), como o vProd
        public BigDecimal desconto = BigDecimal.ZERO;     // 1.32.0: vDesc do item
    }

    /** 1.32.0: soma dos descontos dos itens. */
    public BigDecimal desconto() {
        BigDecimal d = BigDecimal.ZERO;
        for (Item it : itens) if (it.desconto != null) d = d.add(it.desconto);
        return d;
    }

    /** 1.32.0: soma dos itens sem desconto (valor total dos produtos). */
    public BigDecimal totalBruto() {
        BigDecimal t = BigDecimal.ZERO;
        for (Item it : itens) if (it.valorTotal != null) t = t.add(it.valorTotal);
        return t;
    }

    public int numero;
    public int serie;
    public String chave = "";
    public String protocolo = "";
    public LocalDateTime dataEmissao = LocalDateTime.now();
    public String dataAutorizacao = "";      // como veio da SEFAZ (pode ficar vazio)
    public String ambiente = "1";            // 1 producao, 2 homologacao
    public String cpfCnpj = "";
    public String nomeCliente = "";
    public final List<Item> itens = new ArrayList<>();
    public BigDecimal total = BigDecimal.ZERO;
    public String formaPagamento = "DINHEIRO";
    public BigDecimal valorPago = BigDecimal.ZERO;
    public BigDecimal troco = BigDecimal.ZERO;
    public String urlQrCode = "";
    public String urlConsulta = "";
    public String tributos = "";             // Lei 12.741 (valor aproximado dos tributos, se informado)
    public int idPedido;
    public boolean segundaVia;
}
