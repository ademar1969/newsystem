package visao;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Map;

/**
 * Cupom (NFC-e) ou nota (NF-e) AUTORIZADO já ligado a um pedido (tabela vendas).
 *
 * A nota pode ter sido emitida em três lugares, e cada um grava a ligação de um jeito:
 *  1) painel Pedidos Finalizados ........ venda_documento_fiscal.venda_id = pedido
 *  2) módulo de Nota Fiscal (Faturamento)  notas_fiscais.venda_id = pedido (tipo NFE, mesmo valor)
 *  3) caixa (tela de Recebimento) ........ pedidos_finalizados (mesmo cliente, valor e horário) -> nfce_notas
 * Só considera notas AUTORIZADAS (canceladas / rejeitadas não contam).
 */
public class DocumentoFiscalPedido {

    public String modelo = "";   // "65" NFC-e, "55" NF-e
    public int numero;
    public String chave = "";
    public int idNota;           // nfce_notas.ID_NOTA (0 se não estiver nessa tabela)
    public String caminhoPdf = "";

    public boolean nfce() { return "65".equals(modelo); }

    public String descricao() {
        return (nfce() ? "Cupom NFC-e" : "NF-e") + (numero > 0 ? " nº " + numero : "");
    }

    /** Texto curto para a lista: "NFC-e 182" / "NF-e 1661". */
    public String curto() {
        return (nfce() ? "NFC-e" : "NF-e") + (numero > 0 ? " " + numero : "");
    }

    private static final String SEM_EFEITO = "'CANCELADA','REJEITADA','DENEGADA','DESCARTADA','INUTILIZADA'";

    /** Documento autorizado do pedido, ou null se não houver. */
    public static DocumentoFiscalPedido localizar(long idVenda) {
        java.util.Map<Long, DocumentoFiscalPedido> m = localizarVarios(java.util.Collections.singletonList(idVenda));
        return m.get(idVenda);
    }

    /**
     * Documentos de vários pedidos de uma vez (lista de Pedidos Finalizados), numa conexão só.
     * Pedidos sem cupom / nota não entram no mapa.
     */
    public static java.util.Map<Long, DocumentoFiscalPedido> localizarVarios(java.util.List<Long> ids) {
        java.util.Map<Long, DocumentoFiscalPedido> res = new java.util.HashMap<>();
        if (ids == null || ids.isEmpty()) return res;
        try (Connection c = util.Conexao.getConexao()) {
            // cabeçalhos (cliente, valor, data) em blocos de 500
            java.util.Map<Long, Object[]> cab = new java.util.HashMap<>();
            for (int i = 0; i < ids.size(); i += 500) {
                java.util.List<Long> bloco = ids.subList(i, Math.min(ids.size(), i + 500));
                StringBuilder in = new StringBuilder();
                for (int k = 0; k < bloco.size(); k++) in.append(k == 0 ? "?" : ",?");
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id, id_cliente, valor_total, COALESCE(data_venda, data_hora) FROM vendas WHERE id IN (" + in + ")")) {
                    for (int k = 0; k < bloco.size(); k++) ps.setLong(k + 1, bloco.get(k));
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) cab.put(rs.getLong(1), new Object[]{rs.getInt(2), rs.getDouble(3), util.DataBanco.ler(rs, 4)});
                    }
                }
            }
            boolean tDireta = tabelaExiste(c, "venda_documento_fiscal");
            boolean tFat = tabelaExiste(c, "fat_nota_pedido") && tabelaExiste(c, "fat_nota");
            boolean tNotas = tabelaExiste(c, "notas_fiscais");
            boolean tCaixa = tabelaExiste(c, "pedidos_finalizados") && tabelaExiste(c, "nfce_notas");
            boolean tNfce = tabelaExiste(c, "nfce_notas");
            for (Long id : ids) {
                Object[] cb = cab.get(id);
                if (cb == null) continue;
                DocumentoFiscalPedido d = tDireta ? pelaLigacaoDireta(c, id, tNfce) : null;
                if (d == null) d = peloFaturamento(c, id, (Double) cb[1], tFat, tNotas);
                if (d == null && tCaixa) d = peloCaixa(c, (Integer) cb[0], (Double) cb[1], (Timestamp) cb[2]);
                if (d != null) {
                    if (tNfce) completarPelaChave(c, d);
                    res.put(id, d);
                }
            }
        } catch (Exception e) {
            System.err.println("[Documento do pedido] " + e.getMessage());
        }
        return res;
    }

    // 1) Pedidos Finalizados
    private static DocumentoFiscalPedido pelaLigacaoDireta(Connection c, long idVenda, boolean temNfce) {
        String sql = "SELECT v.modelo, v.numero, v.chave FROM venda_documento_fiscal v WHERE v.venda_id = ?"
                + (temNfce
                ? " AND NOT EXISTS (SELECT 1 FROM nfce_notas n WHERE BINARY n.CHAVE = BINARY v.chave AND n.STATUS IN (" + SEM_EFEITO + "))"
                : "")
                + " ORDER BY v.id DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                DocumentoFiscalPedido d = new DocumentoFiscalPedido();
                d.modelo = nv(rs.getString(1)).trim();
                d.numero = rs.getInt(2);
                d.chave = nv(rs.getString(3)).trim();
                return d;
            }
        } catch (Exception e) {
            System.err.println("[Documento do pedido] venda_documento_fiscal: " + e.getMessage());
            return null;
        }
    }

    // 2) Módulo de Nota Fiscal: uma NF-e pode juntar VÁRIOS pedidos (fat_nota_pedido -> fat_nota)
    private static DocumentoFiscalPedido peloFaturamento(Connection c, long idVenda, double total, boolean tFat, boolean tNotas) {
        if (tFat) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT n.MODELO, n.NUMERO, n.CHAVE, n.CAMINHO_PDF FROM fat_nota_pedido p JOIN fat_nota n ON n.ID_FAT = p.ID_FAT "
                            + "WHERE p.ID_VENDA = ? AND UPPER(n.STATUS) = 'AUTORIZADA' AND n.CHAVE IS NOT NULL AND n.CHAVE <> '' "
                            + "ORDER BY n.ID_FAT DESC LIMIT 1")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        DocumentoFiscalPedido d = new DocumentoFiscalPedido();
                        d.modelo = nv(rs.getString(1)).trim();
                        if (d.modelo.isEmpty()) d.modelo = "55";
                        d.numero = rs.getInt(2);
                        d.chave = nv(rs.getString(3)).trim();
                        d.caminhoPdf = nv(rs.getString(4)).trim();
                        return d;
                    }
                }
            } catch (Exception e) {
                System.err.println("[Documento do pedido] fat_nota: " + e.getMessage());
            }
        }
        // notas_fiscais: NF-e com venda_id = pedido e o mesmo valor
        if (!tNotas) return null;
        String sql = "SELECT tipo_doc, numero_nfe, chave_acesso FROM notas_fiscais WHERE venda_id = ? "
                + "AND UPPER(tipo_doc) LIKE '%NFE%' AND UPPER(tipo_doc) NOT LIKE '%NFCE%' "
                + "AND ABS(valor_total - ?) < 0.01 AND (status IS NULL OR UPPER(status) NOT IN (" + SEM_EFEITO + ")) "
                + "AND chave_acesso IS NOT NULL AND chave_acesso <> '' ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idVenda);
            ps.setDouble(2, total);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                DocumentoFiscalPedido d = new DocumentoFiscalPedido();
                d.modelo = "55";
                d.numero = rs.getInt(2);
                d.chave = nv(rs.getString(3)).trim();
                return d;
            }
        } catch (Exception e) {
            System.err.println("[Documento do pedido] notas_fiscais: " + e.getMessage());
            return null;
        }
    }

    // 3) Caixa: pedido fiscal do mesmo cliente, valor e horário (+-15 min) -> nota autorizada
    private static DocumentoFiscalPedido peloCaixa(Connection c, int cliente, double total, Timestamp data) {
        if (data == null) return null;
        long t = data.getTime();
        String sql = "SELECT n.MODELO, n.NUMERO, n.CHAVE FROM pedidos_finalizados p "
                + "JOIN nfce_notas n ON n.ID_PEDIDO = p.ID_PEDIDO AND n.STATUS = 'AUTORIZADA' "
                + "WHERE p.COD_CLIENTE = ? AND ABS(p.VALOR_TOTAL_PEDIDO - ?) < 0.01 "
                + "AND p.DATA_HORA_FINALIZACAO BETWEEN ? AND ? "
                + "ORDER BY ABS(TIMESTAMPDIFF(SECOND, p.DATA_HORA_FINALIZACAO, ?)), n.ID_NOTA DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, cliente);
            ps.setDouble(2, total);
            util.DataBanco.definir(ps, 3, new Timestamp(t - 15L * 60_000));
            util.DataBanco.definir(ps, 4, new Timestamp(t + 15L * 60_000));
            util.DataBanco.definir(ps, 5, new Timestamp(t));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                DocumentoFiscalPedido d = new DocumentoFiscalPedido();
                d.modelo = nv(rs.getString(1)).trim();
                d.numero = rs.getInt(2);
                d.chave = nv(rs.getString(3)).trim();
                return d;
            }
        } catch (Exception e) {
            System.err.println("[Documento do pedido] caixa: " + e.getMessage());
            return null;
        }
    }

    /** ID_NOTA e PDF salvo (nfce_notas guarda NFC-e e NF-e emitidas pelo sistema). */
    private static void completarPelaChave(Connection c, DocumentoFiscalPedido d) {
        if (d.chave.isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT ID_NOTA, MODELO, NUMERO, CAMINHO_PDF FROM nfce_notas WHERE CHAVE = ? ORDER BY ID_NOTA DESC LIMIT 1")) {
            ps.setString(1, d.chave);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    d.idNota = rs.getInt(1);
                    if (d.modelo.isEmpty()) d.modelo = nv(rs.getString(2)).trim();
                    if (d.numero <= 0) d.numero = rs.getInt(3);
                    String pdf = nv(rs.getString(4)).trim();
                    if (d.caminhoPdf.isEmpty() || !new File(d.caminhoPdf).isFile()) d.caminhoPdf = pdf;
                }
            }
        } catch (Exception e) {
            System.err.println("[Documento do pedido] nfce_notas: " + e.getMessage());
        }
        // a chave também diz o modelo (posições 21-22)
        if (d.modelo.isEmpty() && d.chave.length() >= 22) d.modelo = d.chave.substring(20, 22);
    }

    /** PDF do documento (A4 da NF-e ou DANFCE da NFC-e): o salvo ou gerado de novo pelo XML. */
    public File pdf() throws Exception {
        if (!caminhoPdf.isEmpty() && new File(caminhoPdf).isFile()) return new File(caminhoPdf);
        if (nfce()) return fiscal.EmissorNfceService.baixarDanfe(chave);
        return new faturamento.EmissorFaturamentoService().baixarDanfe(chave);
    }

    // ------------------------------------------------------------------
    private static boolean tabelaExiste(Connection c, String tabela) {
        try (ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, tabela, null)) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static double numero(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(String.valueOf(o).replace(",", ".")); } catch (Exception e) { return 0; }
    }
}
