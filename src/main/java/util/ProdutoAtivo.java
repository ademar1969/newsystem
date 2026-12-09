package util;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 1.9.5: produto ATIVO / INATIVO.
 * Coluna produtos.ativo (1 = ativo, 0 = inativo), criada sozinha na primeira vez.
 * Produto inativo não aparece para vender (PDV, orçamento, app do celular), mas continua no cadastro e no histórico.
 * Origem do MSSQL (TabPrecoLoja): status = '9' é inativo.
 */
public final class ProdutoAtivo {

    private static volatile boolean garantida = false;

    private ProdutoAtivo() { }

    /** Cria a coluna produtos.ativo se ainda não existir (uma vez por execução). */
    public static void garantir(Connection c) {
        if (garantida) return;
        synchronized (ProdutoAtivo.class) {
            if (garantida) return;
            try {
                boolean existe;
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'produtos' AND COLUMN_NAME = 'ativo'");
                     ResultSet rs = ps.executeQuery()) {
                    existe = rs.next() && rs.getInt(1) > 0;
                }
                if (!existe) {
                    try (Statement st = c.createStatement()) {
                        st.executeUpdate("ALTER TABLE produtos ADD COLUMN ativo TINYINT(1) NOT NULL DEFAULT 1");
                    }
                }
                garantida = true;
            } catch (Exception e) {
                System.err.println("[ProdutoAtivo] não foi possível criar produtos.ativo: " + e.getMessage());
            }
        }
    }

    /** Trecho SQL " AND <alias>ativo <> 0" (vazio se a coluna não pôde ser criada). alias pode ser "" ou "p.". */
    public static String filtro(Connection c, String alias) {
        garantir(c);
        return garantida ? " AND COALESCE(" + (alias == null ? "" : alias) + "ativo,1) <> 0" : "";
    }

    /** Expressão para o SELECT: "COALESCE(ativo,1)" (ou "1" se a coluna não existir). */
    public static String coluna(Connection c, String alias) {
        garantir(c);
        return garantida ? "COALESCE(" + (alias == null ? "" : alias) + "ativo,1)" : "1";
    }

    /** Lê o ativo de uma linha (true se a coluna não existir no ResultSet). */
    public static boolean ativo(ResultSet rs) {
        try {
            int v = rs.getInt("ativo");
            return rs.wasNull() || v != 0;
        } catch (Exception e) {
            return true;
        }
    }

    /** Ativa / inativa um produto pelo controle. */
    public static void definir(Connection c, int controle, boolean ativo) throws Exception {
        garantir(c);
        try (PreparedStatement ps = c.prepareStatement("UPDATE produtos SET ativo = ? WHERE controle = ?")) {
            ps.setInt(1, ativo ? 1 : 0);
            ps.setInt(2, controle);
            ps.executeUpdate();
        }
    }
}
