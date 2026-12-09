package manufatura;

import manufatura.ManufaturaRepository.Insumo;
import manufatura.ManufaturaRepository.Lote;
import manufatura.ManufaturaRepository.Produto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 1.34.0 - DESCARTE (perda de cerveja do lote ou de insumo vencido/avariado) e RELATÓRIO DE PRODUÇÃO.
 *
 * Descarte de lote: só em PRODUCAO ou QUARENTENA (depois de liberado a cerveja já está no estoque de venda: use o acerto
 * de estoque do sistema). Na quarentena o volume e as unidades diminuem e o custo por litro sobe (o custo total do lote
 * fica nos litros que sobraram). Descartando tudo, o lote vai para REPROVADO.
 * Descarte de insumo: baixa no estoque (movimento DESCARTE) pelo custo médio.
 */
public class ProducaoRepository {

    public static final String LOTE = "LOTE", INSUMO = "INSUMO";

    static void garantir(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_descarte ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, data_hora DATETIME NOT NULL, tipo VARCHAR(10) NOT NULL,"
                    + " lote_id INT NULL, insumo_id INT NULL, descricao VARCHAR(150) NULL, quantidade DECIMAL(15,3) NOT NULL,"
                    + " unidade VARCHAR(10) NULL, custo_unitario DECIMAL(15,4) NOT NULL DEFAULT 0,"
                    + " custo_total DECIMAL(15,2) NOT NULL DEFAULT 0, motivo VARCHAR(300) NOT NULL,"
                    + " usuario VARCHAR(60) NULL, autorizado_por VARCHAR(60) NULL,"
                    + " KEY idx_fab_desc_data (data_hora), KEY idx_fab_desc_lote (lote_id))");
        }
    }

    private Connection conexao() throws SQLException { return new ManufaturaRepository().conexao(); }

    // =====================================================================
    // DESCARTE
    // =====================================================================
    /** @return o lote atualizado. */
    public Lote descartarLote(int loteId, double litros, String motivo, String usuario, String autorizadoPor) throws SQLException {
        if (litros <= 0) throw new SQLException("Informe os litros descartados.");
        if (motivo == null || motivo.trim().isEmpty()) throw new SQLException("Informe o motivo do descarte.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Lote l = ManufaturaRepository.lote(c, loteId, true);
                if (l == null) throw new SQLException("Lote não encontrado.");
                boolean prod = ManufaturaRepository.PRODUCAO.equals(l.status), quar = ManufaturaRepository.QUARENTENA.equals(l.status);
                if (!prod && !quar) throw new SQLException("Só lotes em produção ou em quarentena podem ter descarte (o lote "
                        + l.numero + " está " + l.status + "). Depois de liberado, use o acerto de estoque do produto de venda.");
                double volume = quar ? l.volumeReal : l.volumePrevisto;
                if (litros > volume + 0.0005) throw new SQLException("O lote tem " + ManufaturaRepository.fmt(volume)
                        + " L: não dá para descartar " + ManufaturaRepository.fmt(litros) + " L.");
                double custoLitro;
                if (quar) custoLitro = l.custoLitro;
                else {   // em produção: estimativa pelo custo dos insumos já consumidos
                    double ins = 0;
                    try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(SUM(quantidade * custo_unitario),0)"
                            + " FROM fab_lote_insumo WHERE lote_id = ?")) {
                        ps.setInt(1, loteId);
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) ins = rs.getDouble(1); }
                    }
                    custoLitro = volume > 0 ? ins / volume : 0;
                }
                double resta = ManufaturaRepository.arred3(volume - litros);
                boolean total = resta <= 0.0005;
                Produto p = ManufaturaRepository.produto(c, l.produtoId);
                if (quar) {
                    double unidades = p.litrosPorUnidade > 0 ? ManufaturaRepository.arred3(resta / p.litrosPorUnidade) : 0;
                    double novoCustoLitro = resta > 0 ? ManufaturaRepository.round(l.custoTotal / resta, 4) : l.custoLitro;
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET volume_real = ?, unidades = ?,"
                            + " custo_litro = ?, litros_descartados = litros_descartados + ? WHERE id = ?")) {
                        ps.setDouble(1, resta);
                        ps.setDouble(2, unidades);
                        ps.setDouble(3, novoCustoLitro);
                        ps.setDouble(4, litros);
                        ps.setInt(5, loteId);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET volume_previsto = ?,"
                            + " litros_descartados = litros_descartados + ? WHERE id = ?")) {
                        ps.setDouble(1, total ? l.volumePrevisto : resta);   // descarte total: guarda o volume original
                        ps.setDouble(2, litros);
                        ps.setInt(3, loteId);
                        ps.executeUpdate();
                    }
                }
                registrar(c, LOTE, loteId, null, "Lote " + l.numero + " - " + l.produto, litros, "L", custoLitro, motivo, usuario,
                        autorizadoPor);
                if (total) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET status = ?, motivo_reprovacao = ?,"
                            + " liberado_por = ?, data_liberacao = ? WHERE id = ?")) {
                        ps.setString(1, ManufaturaRepository.REPROVADO);
                        ps.setString(2, ManufaturaRepository.corta("Descarte total: " + motivo.trim(), 300));
                        ps.setString(3, ManufaturaRepository.corta(autorizadoPor, 60));
                        ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
                        ps.setInt(5, loteId);
                        ps.executeUpdate();
                    }
                    FabricaRepository.liberarDoLote(c, loteId, usuario, "Lote descartado: " + ManufaturaRepository.corta(motivo.trim(), 150));
                }
                c.commit();
                return ManufaturaRepository.lote(c, loteId, false);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Baixa de insumo vencido / avariado / contaminado. @return o novo saldo. */
    public double descartarInsumo(int insumoId, double quantidade, String motivo, String usuario, String autorizadoPor)
            throws SQLException {
        if (quantidade <= 0) throw new SQLException("Informe a quantidade descartada.");
        if (motivo == null || motivo.trim().isEmpty()) throw new SQLException("Informe o motivo do descarte.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Insumo i = ManufaturaRepository.travarInsumo(c, insumoId);
                if (quantidade > i.estoque + 0.0005) throw new SQLException("O estoque de " + i.descricao + " é "
                        + ManufaturaRepository.fmt(i.estoque) + " " + i.unidade + ".");
                double novo = ManufaturaRepository.arred3(i.estoque - quantidade);
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET estoque = ? WHERE id = ?")) {
                    ps.setDouble(1, novo);
                    ps.setInt(2, insumoId);
                    ps.executeUpdate();
                }
                ManufaturaRepository.movimentoInsumo(c, insumoId, "DESCARTE", -quantidade, i.custoUnitario, i.estoque, novo,
                        "DESCARTE", null, usuario, motivo);
                registrar(c, INSUMO, null, insumoId, i.descricao, quantidade, i.unidade, i.custoUnitario, motivo, usuario, autorizadoPor);
                c.commit();
                return novo;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void registrar(Connection c, String tipo, Integer lote, Integer insumo, String desc, double qtd, String un,
                                  double custoUn, String motivo, String usuario, String autorizado) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_descarte (data_hora, tipo, lote_id, insumo_id, descricao,"
                + " quantidade, unidade, custo_unitario, custo_total, motivo, usuario, autorizado_por) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setTimestamp(1, new Timestamp(System.currentTimeMillis()));
            ps.setString(2, tipo);
            if (lote == null) ps.setNull(3, java.sql.Types.INTEGER); else ps.setInt(3, lote);
            if (insumo == null) ps.setNull(4, java.sql.Types.INTEGER); else ps.setInt(4, insumo);
            ps.setString(5, ManufaturaRepository.corta(desc, 150));
            ps.setDouble(6, qtd);
            ps.setString(7, un);
            ps.setDouble(8, ManufaturaRepository.round(custoUn, 4));
            ps.setDouble(9, ManufaturaRepository.arred2(qtd * custoUn));
            ps.setString(10, ManufaturaRepository.corta(motivo.trim(), 300));
            ps.setString(11, ManufaturaRepository.corta(usuario, 60));
            ps.setString(12, ManufaturaRepository.corta(autorizado, 60));
            ps.executeUpdate();
        }
    }

    /** Descartes do período: {data, tipo, descrição, quantidade, unidade, custo total, motivo, usuário, autorizado por}. */
    public List<Object[]> descartes(Date de, Date ate) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT data_hora, tipo, descricao, quantidade,"
                + " unidade, custo_total, motivo, usuario, autorizado_por FROM fab_descarte WHERE data_hora >= ? AND data_hora < ?"
                + " ORDER BY data_hora DESC")) {
            periodo(ps, 1, de, ate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{rs.getTimestamp(1), rs.getString(2), rs.getString(3), rs.getDouble(4),
                        ManufaturaRepository.nv(rs.getString(5)), rs.getDouble(6), rs.getString(7),
                        ManufaturaRepository.nv(rs.getString(8)), ManufaturaRepository.nv(rs.getString(9))});
            }
        }
        return l;
    }

    // =====================================================================
    // RELATÓRIO DE PRODUÇÃO
    // =====================================================================
    /** Lote produzido = terminou a produção (foi para a quarentena) no período; base = data de envio para a quarentena. */
    public static class LinhaProduto {
        public String produto;
        public int lotes;
        public double previsto, litros, unidades, descartados, custoTotal;

        public double custoLitro() { return litros > 0 ? custoTotal / litros : 0; }

        public double rendimento() { return previsto > 0 ? litros * 100 / previsto : 0; }
    }

    public List<LinhaProduto> porProduto(Date de, Date ate) throws SQLException {
        List<LinhaProduto> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT f.descricao, COUNT(*),"
                + " SUM(l.volume_previsto), SUM(COALESCE(l.volume_real,0)), SUM(COALESCE(l.unidades,0)), SUM(l.litros_descartados),"
                + " SUM(COALESCE(l.custo_total,0)) FROM fab_lote l JOIN fab_produto f ON f.id = l.produto_id"
                + " WHERE l.data_quarentena >= ? AND l.data_quarentena < ? GROUP BY f.descricao ORDER BY 4 DESC")) {
            periodo(ps, 1, de, ate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LinhaProduto x = new LinhaProduto();
                    x.produto = rs.getString(1);
                    x.lotes = rs.getInt(2);
                    x.previsto = rs.getDouble(3);
                    x.litros = rs.getDouble(4);
                    x.unidades = rs.getDouble(5);
                    x.descartados = rs.getDouble(6);
                    x.custoTotal = rs.getDouble(7);
                    l.add(x);
                }
            }
        }
        return l;
    }

    /** Lotes que terminaram a produção no período (os mais recentes primeiro). */
    public List<Lote> lotesDoPeriodo(Date de, Date ate) throws SQLException {
        List<Lote> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT id FROM fab_lote"
                + " WHERE data_quarentena >= ? AND data_quarentena < ? ORDER BY data_quarentena DESC")) {
            periodo(ps, 1, de, ate);
            List<Integer> ids = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getInt(1)); }
            for (int id : ids) l.add(ManufaturaRepository.lote(c, id, false));
        }
        return l;
    }

    /** Produção dos últimos N meses: {"MM/aaaa", litros produzidos, litros de cerveja descartados}. */
    public List<Object[]> mensal(int meses) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        cal.add(java.util.Calendar.MONTH, -(meses - 1));
        try (Connection c = conexao();
             PreparedStatement pp = c.prepareStatement("SELECT COALESCE(SUM(volume_real),0) FROM fab_lote"
                     + " WHERE data_quarentena >= ? AND data_quarentena < ?");
             PreparedStatement pd = c.prepareStatement("SELECT COALESCE(SUM(quantidade),0) FROM fab_descarte"
                     + " WHERE tipo = 'LOTE' AND data_hora >= ? AND data_hora < ?")) {
            for (int i = 0; i < meses; i++) {
                Date ini = cal.getTime();
                cal.add(java.util.Calendar.MONTH, 1);
                Date fim = cal.getTime();
                double prod, desc;
                pp.setTimestamp(1, new Timestamp(ini.getTime()));
                pp.setTimestamp(2, new Timestamp(fim.getTime()));
                try (ResultSet rs = pp.executeQuery()) { rs.next(); prod = rs.getDouble(1); }
                pd.setTimestamp(1, new Timestamp(ini.getTime()));
                pd.setTimestamp(2, new Timestamp(fim.getTime()));
                try (ResultSet rs = pd.executeQuery()) { rs.next(); desc = rs.getDouble(1); }
                l.add(new Object[]{new java.text.SimpleDateFormat("MM/yyyy").format(ini), prod, desc});
            }
        }
        return l;
    }

    /** de 00:00 até o fim do dia "ate". */
    private static void periodo(PreparedStatement ps, int i, Date de, Date ate) throws SQLException {
        ps.setTimestamp(i, new Timestamp(inicioDia(de).getTime()));
        ps.setTimestamp(i + 1, new Timestamp(inicioDia(ate).getTime() + 86400000L));
    }

    private static Date inicioDia(Date d) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTime(d);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTime();
    }
}
