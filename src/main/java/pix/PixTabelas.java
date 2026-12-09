package pix;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Cria (se ainda nao existirem) as tabelas do modulo PIX:
 *
 *  pix_conta     -> contas / chaves PIX usadas para receber (banco, agencia, conta, chave,
 *                   credenciais da API do banco e certificado)
 *  pix_cobranca  -> cada QR Code gerado no fechamento da venda (F12) e a baixa do pagamento
 *
 * Nenhuma tabela existente do sistema e alterada.
 */
public final class PixTabelas {

    private static volatile boolean verificado = false;

    private PixTabelas() { }

    public static synchronized void garantir(Connection c) throws SQLException {
        if (verificado) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS pix_conta ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY,"
                    + " descricao VARCHAR(60) NOT NULL,"
                    + " banco_codigo VARCHAR(5) NOT NULL DEFAULT '237',"
                    + " banco_nome VARCHAR(40) NOT NULL DEFAULT 'BRADESCO',"
                    + " agencia VARCHAR(10) NULL,"
                    + " conta VARCHAR(20) NULL,"
                    + " conta_digito VARCHAR(2) NULL,"
                    + " tipo_chave VARCHAR(10) NOT NULL DEFAULT 'CNPJ',"
                    + " chave VARCHAR(77) NOT NULL,"
                    + " nome_recebedor VARCHAR(25) NOT NULL,"
                    + " cidade_recebedor VARCHAR(15) NOT NULL,"
                    + " ambiente CHAR(1) NOT NULL DEFAULT 'H',"            // H = homologacao, P = producao
                    + " modo VARCHAR(10) NOT NULL DEFAULT 'API',"          // API = cobranca com baixa automatica | ESTATICO = so QR, baixa manual
                    + " client_id VARCHAR(200) NULL,"
                    + " client_secret VARCHAR(200) NULL,"
                    + " certificado_caminho VARCHAR(255) NULL,"
                    + " certificado_senha VARCHAR(100) NULL,"
                    + " url_api VARCHAR(150) NULL,"
                    + " url_token VARCHAR(150) NULL,"
                    + " expiracao_seg INT NOT NULL DEFAULT 900,"
                    + " intervalo_consulta_seg INT NOT NULL DEFAULT 3,"
                    + " permite_baixa_manual TINYINT(1) NOT NULL DEFAULT 1,"
                    + " padrao TINYINT(1) NOT NULL DEFAULT 0,"
                    + " ativo TINYINT(1) NOT NULL DEFAULT 1,"
                    + " atualizado_em DATETIME NULL,"
                    + " atualizado_por VARCHAR(30) NULL)");

            st.execute("CREATE TABLE IF NOT EXISTS pix_cobranca ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + " txid VARCHAR(35) NOT NULL,"
                    + " conta_id INT NOT NULL,"
                    + " valor DECIMAL(15,2) NOT NULL,"
                    + " status VARCHAR(15) NOT NULL DEFAULT 'GERADA',"   // GERADA, ATIVA, PAGA, BAIXA_MANUAL, CANCELADA, EXPIRADA, ERRO
                    + " emv TEXT NULL,"
                    + " location VARCHAR(120) NULL,"
                    + " id_cliente INT NULL,"
                    + " nome_cliente VARCHAR(100) NULL,"
                    + " cpf_cnpj VARCHAR(20) NULL,"
                    + " ip_terminal VARCHAR(40) NULL,"
                    + " usuario VARCHAR(30) NULL,"
                    + " criada_em DATETIME NOT NULL,"
                    + " expira_em DATETIME NULL,"
                    + " paga_em DATETIME NULL,"
                    + " e2eid VARCHAR(40) NULL,"
                    + " valor_pago DECIMAL(15,2) NULL,"
                    + " pagador VARCHAR(120) NULL,"
                    + " id_venda BIGINT NULL,"
                    + " id_pedido INT NULL,"
                    + " baixa_usuario VARCHAR(30) NULL,"
                    + " obs VARCHAR(255) NULL,"
                    + " ultima_resposta TEXT NULL,"
                    + " UNIQUE KEY uk_pix_txid (txid),"
                    + " KEY idx_pix_status (status),"
                    + " KEY idx_pix_criada (criada_em),"
                    + " KEY idx_pix_venda (id_venda))");
        }
        adicionarColunaSeFaltar(c, "pix_conta", "permite_baixa_manual", "TINYINT(1) NOT NULL DEFAULT 1");
        adicionarColunaSeFaltar(c, "pix_cobranca", "pagador", "VARCHAR(120) NULL");
        verificado = true;
    }

    private static void adicionarColunaSeFaltar(Connection c, String tabela, String coluna, String def) throws SQLException {
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getColumns(c.getCatalog(), null, tabela, coluna)) {
            if (rs.next()) return;
        }
        try (Statement st = c.createStatement()) {
            st.execute("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + def);
        }
    }
}
