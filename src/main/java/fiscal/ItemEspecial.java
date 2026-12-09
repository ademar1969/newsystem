package fiscal;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

/**
 * 1.31.4: item do pedido SEM VALOR (tecla F9 na tela de vendas): BRINDE, BONIFICADO, TROCA ou CONSIGNADO.
 * Entra no pedido com valor zero, baixa o estoque e sai na Ordem de Entrega com o tipo na linha do produto.
 * Na NF-e / NFC-e o item NAO vai (a nota nao aceita item zerado): vai escrito nas observacoes (infCpl).
 * O tipo fica em pre_vendas.TIPO_ITEM e itens_venda.tipo_item.
 */
public final class ItemEspecial {

    private ItemEspecial() { }

    public static final String[] TIPOS = {"BRINDE", "BONIFICADO", "TROCA", "CONSIGNADO"};

    /** Marca usada na observacao da nota (a Ordem de Entrega tira essas partes: ja estao na linha do item). */
    public static final String MARCA_OBS = "(SEM VALOR)";

    /** Tipo valido em maiusculas, ou "" se nao for item especial. */
    public static String normalizar(Object tipo) {
        if (tipo == null) return "";
        String t = tipo.toString().trim().toUpperCase();
        for (String x : TIPOS) if (x.equals(t)) return x;
        return "";
    }

    public static boolean especial(Object tipo) {
        return !normalizar(tipo).isEmpty();
    }

    private static volatile boolean colunasOk = false;

    /** Cria as colunas pre_vendas.TIPO_ITEM e itens_venda.tipo_item (uma vez por execucao). */
    public static void garantirColunas(Connection c) {
        if (colunasOk) return;
        try {
            adicionar(c, "pre_vendas", "TIPO_ITEM", "VARCHAR(12) NULL");
            adicionar(c, "itens_venda", "tipo_item", "VARCHAR(12) NULL");
            adicionar(c, "itens_venda", "faturado_qtd", "DECIMAL(12,3) NULL");      // quanto ja foi faturado (venda efetiva)
            adicionar(c, "itens_venda", "faturado_pedidos", "VARCHAR(80) NULL");    // pedidos que faturaram o item
            adicionar(c, "itens_venda", "devolvido_qtd", "DECIMAL(12,3) NULL");     // 1.31.5: quanto voltou ao estoque (nao consumido)
            colunasOk = true;
        } catch (Exception e) {
            System.err.println("[Item sem valor] Colunas do tipo do item: " + e.getMessage());
        }
    }

    private static void adicionar(Connection c, String tabela, String coluna, String tipo) throws Exception {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                     + "AND TABLE_NAME = '" + tabela + "' AND COLUMN_NAME = '" + coluna + "'")) {
            if (rs.next() && rs.getInt(1) > 0) return;
        }
        // tabela inexistente (base nova): nada a fazer
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
                     + "AND TABLE_NAME = '" + tabela + "'")) {
            if (!rs.next() || rs.getInt(1) == 0) return;
        }
        try (Statement st = c.createStatement()) {
            st.executeUpdate("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + tipo);
            System.out.println("[Item sem valor] Coluna " + tabela + "." + coluna + " criada.");
        }
    }

    /**
     * Texto das observacoes da nota com os itens sem valor, ex.:
     * "BONIFICADO (SEM VALOR): 2 UN - CHOPP PILSEN 30L (COD 123)". Vazio se nao houver.
     */
    public static String observacao(List<ItemNfce> itens) {
        StringBuilder sb = new StringBuilder();
        if (itens == null) return "";
        for (ItemNfce it : itens) {
            String t = normalizar(it.tipoEspecial);
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" | ");
            sb.append(t).append(' ').append(MARCA_OBS).append(": ")
                    .append(quantidade(it.quantidade)).append(' ')
                    .append(it.unidade == null || it.unidade.trim().isEmpty() ? "UN" : it.unidade.trim().toUpperCase())
                    .append(" - ").append(it.descricao == null ? "" : it.descricao.trim().toUpperCase())
                    .append(" (COD ").append(it.codigoNota()).append(')');
        }
        return sb.toString();
    }

    /** Junta a observacao existente com a dos itens sem valor. */
    public static String juntarObservacao(String obs, List<ItemNfce> itens) {
        String extra = observacao(itens);
        String o = obs == null ? "" : obs.trim();
        if (extra.isEmpty()) return o;
        return o.isEmpty() ? extra : o + " | " + extra;
    }

    /** Quantos itens COM valor (que vao na nota) a lista tem. */
    public static int itensDaNota(List<ItemNfce> itens) {
        int n = 0;
        if (itens != null) for (ItemNfce it : itens) if (!especial(it.tipoEspecial)) n++;
        return n;
    }

    public static final String MSG_SO_SEM_VALOR =
            "Este pedido só tem itens SEM VALOR (brinde / bonificado / troca / consignado).\n"
                    + "A nota não aceita item zerado: inclua ao menos um item com valor, ou imprima só a Ordem de Entrega.";

    private static String quantidade(BigDecimal q) {
        if (q == null) return "1";
        BigDecimal s = q.stripTrailingZeros();
        if (s.scale() < 0) s = s.setScale(0);
        return s.toPlainString().replace('.', ',');
    }
}
