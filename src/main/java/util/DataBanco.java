package util;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Data/hora das colunas gravadas pelo proprio MySQL (NOW(), CURRENT_TIMESTAMP), que ficam na hora local.
 * A conexao usa serverTimezone=UTC: com getTimestamp/setTimestamp essas colunas saem 3 horas para tras.
 * NAO usar nas colunas que o Java grava com setTimestamp (orcamento, fab_*, sefaz_dfe, equipamento_*, pre_vendas):
 * nelas a ida e a volta ja se compensam.
 */
public final class DataBanco {
    private DataBanco() { }

    public static Timestamp ler(ResultSet rs, String coluna) throws SQLException {
        return converter(rs.getObject(coluna, LocalDateTime.class));
    }

    public static Timestamp ler(ResultSet rs, int coluna) throws SQLException {
        return converter(rs.getObject(coluna, LocalDateTime.class));
    }

    /** Parametro de filtro ou gravacao numa dessas colunas. */
    public static void definir(PreparedStatement ps, int posicao, Timestamp data) throws SQLException {
        ps.setObject(posicao, data == null ? null : data.toLocalDateTime());
    }

    private static Timestamp converter(LocalDateTime d) { return d == null ? null : Timestamp.valueOf(d); }
}
