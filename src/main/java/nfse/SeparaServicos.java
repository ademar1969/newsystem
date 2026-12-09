package nfse;

import fiscal.ItemNfce;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Um pedido unico, faturado em duas notas: os PRODUTOS vao na NFC-e / NF-e e os SERVICOS (produto marcado
 * "E servico") na NFS-e. Aqui os itens de servico saem da lista da nota de produtos.
 */
public final class SeparaServicos {

    private SeparaServicos() { }

    /** Tira da lista os itens de servico. Devolve a soma retirada (0 = nada mudou). */
    public static BigDecimal tirarServicos(List<ItemNfce> itens) {
        BigDecimal tirado = BigDecimal.ZERO;
        if (itens == null || itens.isEmpty()) return tirado;
        List<Integer> ids = new ArrayList<>();
        for (ItemNfce it : itens) if (it.idProduto > 0) ids.add(it.idProduto);
        Set<Integer> serv = NfseRepository.servicos(ids);
        if (serv.isEmpty()) return tirado;
        for (Iterator<ItemNfce> i = itens.iterator(); i.hasNext(); ) {
            ItemNfce it = i.next();
            if (it.idProduto > 0 && serv.contains(it.idProduto)) {
                tirado = tirado.add(it.valorTotal == null ? BigDecimal.ZERO : it.valorTotal);
                i.remove();
            }
        }
        return tirado;
    }

    public static String mensagemSoServico(String doc) {
        return "Este pedido só tem SERVIÇOS: serviço não sai em " + doc + ".\n"
                + "Finalize o pedido e emita a NFS-e (Pedidos finalizados > NFS-e, ou Vendas > Consulta de Notas Fiscais).";
    }
}
