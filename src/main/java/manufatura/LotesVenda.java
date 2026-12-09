package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1.34.0 - Número do lote de fabricação na observação da NF-e / NFC-e e do pedido.
 *
 * O lote LIBERADO da Manufatura grava em fab_lote.documento_estoque "LOTE &lt;número&gt; -&gt; &lt;controle&gt;" (o produto
 * de venda que recebeu as unidades). Para cada produto vendido que veio da fábrica, o lote é estimado pelo critério
 * PEPS (primeiro que entra, primeiro que sai): os lotes mais novos cobrem o estoque que sobrou; a quantidade vendida
 * sai do mais antigo que ainda tem saldo.
 *
 * Texto: "LOTE FABRICACAO: CHOPP PILSEN: PIL-261209-01 VAL 07/06/2027". Sem Manufatura (sem fab_lote) devolve "".
 */
public final class LotesVenda {

    public static final String MARCA = "LOTE FABRICACAO";

    private LotesVenda() { }

    /** Abre a conexão; nunca lança erro (a nota sai sem o lote). */
    public static String texto(Map<Integer, Double> qtdPorControle) {
        if (qtdPorControle == null || qtdPorControle.isEmpty()) return "";
        try (Connection c = util.Conexao.getConexao()) {
            return texto(c, qtdPorControle);
        } catch (Throwable semManufatura) {
            return "";
        }
    }

    /** Texto com os lotes dos produtos (controle -> quantidade vendida). "" se nenhum veio da fábrica. */
    public static String texto(Connection c, Map<Integer, Double> qtdPorControle) {
        if (qtdPorControle == null || qtdPorControle.isEmpty()) return "";
        List<String> partes = new ArrayList<>();
        for (Map.Entry<Integer, Double> e : qtdPorControle.entrySet()) {
            try {
                String t = lotesDoProduto(c, e.getKey(), e.getValue() == null ? 0 : e.getValue());
                if (!t.isEmpty()) partes.add(t);
            } catch (Exception semTabela) {
                return "";   // base sem a Manufatura
            }
        }
        return partes.isEmpty() ? "" : MARCA + ": " + String.join("; ", partes);
    }

    private static String lotesDoProduto(Connection c, int controle, double vendido) throws Exception {
        // lotes liberados para este produto de venda, do mais novo para o mais antigo
        List<Object[]> lotes = new ArrayList<>();   // {numero, unidades, validade}
        try (PreparedStatement ps = c.prepareStatement("SELECT numero, unidades, data_validade FROM fab_lote"
                + " WHERE status = 'LIBERADO' AND documento_estoque LIKE ? ORDER BY data_liberacao DESC, id DESC LIMIT 60")) {
            ps.setString(1, "LOTE % -> " + controle);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) lotes.add(new Object[]{rs.getString(1), rs.getDouble(2), rs.getDate(3)});
            }
        }
        if (lotes.isEmpty()) return "";
        String descricao = "";
        double estoque = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM produtos WHERE controle = ?")) {
            ps.setInt(1, controle);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    try { descricao = nv(rs.getString("descricao")); } catch (Exception ignore) { }
                    try { estoque = rs.getDouble("saldo_estoque"); } catch (Exception semColuna) {
                        try { estoque = rs.getDouble("estoque"); } catch (Exception ignore) { }
                    }
                }
            }
        }
        // a venda já baixou o estoque: antes dela havia "estoque + vendido", coberto pelos lotes mais novos
        double antes = Math.max(0, estoque) + Math.max(0, vendido), acum = 0;
        int ultimo = 0;   // índice do lote mais antigo que ainda tinha saldo
        for (int i = 0; i < lotes.size(); i++) {
            ultimo = i;
            acum += (Double) lotes.get(i)[1];
            if (acum >= antes - 0.0005) break;
        }
        // saldo do lote mais antigo = o que sobra dele depois dos mais novos
        double saldoMaisAntigo = (Double) lotes.get(ultimo)[1] - Math.max(0, acum - antes);
        Set<Integer> usados = new LinkedHashSet<>();
        double falta = Math.max(vendido, 0.0005);
        for (int i = ultimo; i >= 0 && falta > 0.0005; i--) {
            usados.add(i);
            falta -= i == ultimo ? saldoMaisAntigo : (Double) lotes.get(i)[1];
        }
        if (usados.isEmpty()) usados.add(0);
        SimpleDateFormat d = new SimpleDateFormat("dd/MM/yyyy");
        StringBuilder sb = new StringBuilder();
        for (int i : usados) {
            Object[] l = lotes.get(i);
            if (sb.length() > 0) sb.append(", ");
            sb.append(l[0]);
            if (l[2] != null) sb.append(" VAL ").append(d.format((Date) l[2]));
        }
        String desc = descricao.length() > 40 ? descricao.substring(0, 40) : descricao;
        return (desc.isEmpty() ? String.valueOf(controle) : desc) + ": " + sb;
    }

    /** Junta o texto dos lotes na observação (não repete se já estiver lá). */
    public static String juntar(String observacao, String lotes) {
        String obs = observacao == null ? "" : observacao.trim();
        if (lotes == null || lotes.isEmpty() || obs.toUpperCase().contains(MARCA)) return obs;
        return obs.isEmpty() ? lotes : obs + " | " + lotes;
    }

    /** Soma as quantidades por controle (o mesmo produto pode estar em várias linhas). */
    public static void somar(Map<Integer, Double> m, int controle, double qtd) {
        if (controle <= 0) return;
        m.merge(controle, qtd, Double::sum);
    }

    public static Map<Integer, Double> mapa() { return new LinkedHashMap<>(); }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
