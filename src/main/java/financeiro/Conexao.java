package financeiro;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;

/** 1.34.0 - Financeiro (vindo do VendasNFe) usando o banco do NewSystem. */
final class Conexao {
    private Conexao() { }

    static Connection getConexao() throws SQLException { return util.Conexao.getConexao(); }

    /** Pasta onde gravar os relatórios (a pasta do sistema). */
    static File pastaParaNovoArquivo() {
        File p = util.Conexao.pastaDoSistema();
        return p == null ? new File(System.getProperty("user.dir", ".")).getAbsoluteFile() : p;
    }
}
