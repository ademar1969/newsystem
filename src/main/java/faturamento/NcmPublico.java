package faturamento;

import java.awt.Component;
import java.io.IOException;
import java.util.List;

/**
 * 1.12.1: acesso publico a pesquisa de NCM do Faturamento (tabela oficial Siscomex / BrasilAPI),
 * usado tambem pela NFC-e / NF-e do caixa quando a SEFAZ rejeita o NCM.
 */
public final class NcmPublico {

    private NcmPublico() { }

    /** Abre a pesquisa de NCM na internet ja com a descricao do produto. Devolve o NCM escolhido (8 numeros) ou null. */
    public static String pesquisar(Component pai, String descricaoProduto, String ncmAtual) {
        return DialogoBuscaNcm.escolher(pai, descricaoProduto, ncmAtual);
    }

    /**
     * Confere o NCM na tabela oficial vigente (baixada/cache).
     * @return descricao do NCM se existe; "" se NAO existe; null se a tabela nao pode ser consultada agora.
     */
    public static String descricaoOficial(String ncm) {
        String n = ncm == null ? "" : ncm.replaceAll("[^0-9]", "");
        if (n.length() != 8) return "";
        try {
            List<BuscaNcmService.Ncm> todos = BuscaNcmService.carregarTabela();
            for (BuscaNcmService.Ncm x : todos) if (x.codigo.equals(n)) return x.item == null || x.item.isEmpty() ? x.descricao : x.item;
            return "";
        } catch (IOException e) {
            return null;
        }
    }

    public static String formatar(String ncm) {
        return BuscaNcmService.formatar(ncm == null ? "" : ncm.replaceAll("[^0-9]", ""));
    }
}
