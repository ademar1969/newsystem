package estoque;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/**
 * Cria as tabelas novas (se ainda não existirem) e descobre quais colunas de
 * estoque a tabela 'produtos' tem. A tabela 'produtos' nunca é alterada.
 */
public final class TabelasEstoque {

    private static volatile boolean verificado = false;
    private static Set<String> colunasEstoque; // saldo_estoque e/ou estoque

    private TabelasEstoque() {}

    public static synchronized void garantir(Connection c) throws SQLException {
        if (verificado) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS produto_complemento (" +
                    " controle INT NOT NULL PRIMARY KEY," +
                    " armazem VARCHAR(30) NULL, corredor VARCHAR(10) NULL," +
                    " prateleira VARCHAR(10) NULL, posicao VARCHAR(10) NULL," +
                    " obs_local VARCHAR(100) NULL," +
                    " controla_unidades TINYINT(1) NOT NULL DEFAULT 0)");

            st.execute("CREATE TABLE IF NOT EXISTS equipamento_unidade (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY," +
                    " controle INT NOT NULL," +
                    " identificacao VARCHAR(30) NOT NULL," +
                    " status VARCHAR(15) NOT NULL DEFAULT 'DISPONIVEL'," +
                    " cliente_id VARCHAR(20) NULL, cliente_nome VARCHAR(100) NULL," +
                    " data_saida DATETIME NULL, pedido VARCHAR(20) NULL, obs VARCHAR(150) NULL," +
                    " placa_ativo VARCHAR(40) NULL, fornecedor_nome VARCHAR(100) NULL, data_fornecedor DATETIME NULL," +
                    " proprietario VARCHAR(100) NULL," +
                    " UNIQUE KEY uk_equip_ident (controle, identificacao)," +
                    " KEY idx_equip_status (status), KEY idx_equip_cliente (cliente_nome))");

            st.execute("CREATE TABLE IF NOT EXISTS equipamento_movimento (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY," +
                    " unidade_id INT NOT NULL, controle INT NOT NULL," +
                    " identificacao VARCHAR(30) NOT NULL, tipo VARCHAR(12) NOT NULL," +
                    " cliente_id VARCHAR(20) NULL, cliente_nome VARCHAR(100) NULL," +
                    " pedido VARCHAR(20) NULL, data DATETIME NOT NULL," +
                    " usuario VARCHAR(30) NULL, obs VARCHAR(150) NULL," +
                    " KEY idx_mov_unidade (unidade_id), KEY idx_mov_cliente (cliente_nome))");

            // Liga cada item vendido no PDV (pre_vendas) às unidades que foram para o cliente
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_venda_vinculo (" +
                    " id_pre_venda INT NOT NULL, unidade_id INT NOT NULL," +
                    " data DATETIME NOT NULL, ativo TINYINT(1) NOT NULL DEFAULT 1," +
                    " PRIMARY KEY (id_pre_venda, unidade_id), KEY idx_vinc_unidade (unidade_id, ativo))");

            // Liga cada venda finalizada (vendas / itens_venda) às unidades que foram para o cliente
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_venda_item (" +
                    " venda_id BIGINT NOT NULL, controle INT NOT NULL, unidade_id INT NOT NULL," +
                    " data DATETIME NOT NULL, ativo TINYINT(1) NOT NULL DEFAULT 1," +
                    " PRIMARY KEY (venda_id, controle, unidade_id), KEY idx_vitem_unidade (unidade_id, ativo))");

            // Configurações simples (ex.: data de início da leitura das vendas)
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_config (" +
                    " chave VARCHAR(40) NOT NULL PRIMARY KEY, valor VARCHAR(100) NULL)");

            // 1.9.4: pedido à fábrica (cheios pedidos x vazios enviados; empréstimo / devolução)
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_pedido (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY, fornecedor VARCHAR(100) NOT NULL, documento VARCHAR(40) NULL," +
                    " data DATETIME NOT NULL, usuario VARCHAR(30) NULL, status VARCHAR(15) NOT NULL DEFAULT 'ENVIADO'," +
                    " obs VARCHAR(200) NULL, data_recebido DATETIME NULL, devolucao_aceita TINYINT(1) NOT NULL DEFAULT 0," +
                    " KEY idx_ped_forn (fornecedor, status))");
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_pedido_item (" +
                    " pedido_id INT NOT NULL, controle INT NOT NULL, qtd_pedida INT NOT NULL DEFAULT 0," +
                    " qtd_enviada INT NOT NULL DEFAULT 0, qtd_devolucao INT NOT NULL DEFAULT 0, qtd_emprestimo INT NOT NULL DEFAULT 0," +
                    " qtd_recebida INT NOT NULL DEFAULT 0, PRIMARY KEY (pedido_id, controle))");
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_pedido_unidade (" +
                    " pedido_id INT NOT NULL, unidade_id INT NOT NULL, tipo VARCHAR(12) NOT NULL," +
                    " data DATETIME NOT NULL, PRIMARY KEY (pedido_id, unidade_id, tipo), KEY idx_pedu_unid (unidade_id))");
            // 1.10.0: agenda digitada na venda (aplicada na unidade quando ela for ligada a venda)
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_agenda_venda (" +
                    " venda_id BIGINT NOT NULL, controle INT NOT NULL, data_entrega DATE NULL, data_evento DATE NULL," +
                    " data_retirada DATE NULL, PRIMARY KEY (venda_id, controle))");
            // 1.10.0: ficha (kit) do equipamento - o que acompanha a chopeira
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_kit (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY, controle INT NOT NULL, ordem INT NOT NULL DEFAULT 0," +
                    " tipo VARCHAR(15) NOT NULL DEFAULT 'ITEM', descricao VARCHAR(120) NOT NULL, quantidade DECIMAL(10,2) NOT NULL DEFAULT 1," +
                    " ler_codigo TINYINT(1) NOT NULL DEFAULT 0, obs VARCHAR(120) NULL, KEY idx_kit_ctrl (controle))");
            // 1.10.0: peso do cilindro de CO2 pela quantidade de chopp (litros)
            st.execute("CREATE TABLE IF NOT EXISTS equipamento_co2 (" +
                    " ate_litros INT NOT NULL PRIMARY KEY, peso_kg DECIMAL(6,2) NOT NULL, obs VARCHAR(60) NULL)");
            // 1.10.0: controle de anexos (codigos lidos na venda: chopeira, barril, cilindro, transformador...)
            st.execute("CREATE TABLE IF NOT EXISTS venda_anexo (" +
                    " id INT AUTO_INCREMENT PRIMARY KEY, venda_id BIGINT NOT NULL, tipo VARCHAR(15) NOT NULL," +
                    " codigo VARCHAR(40) NOT NULL, unidade_id INT NULL, descricao VARCHAR(150) NULL," +
                    " cliente_id VARCHAR(20) NULL, cliente_nome VARCHAR(100) NULL, data DATETIME NOT NULL, usuario VARCHAR(30) NULL," +
                    " KEY idx_anexo_venda (venda_id), KEY idx_anexo_cod (codigo))");
            // 1.9.4: coordenadas dos clientes para o mapa (geocodificadas uma vez pelo OpenStreetMap)
            st.execute("CREATE TABLE IF NOT EXISTS cliente_geo (" +
                    " cliente_chave VARCHAR(120) NOT NULL PRIMARY KEY, endereco VARCHAR(300) NULL," +
                    " lat DOUBLE NULL, lon DOUBLE NULL, encontrado TINYINT(1) NOT NULL DEFAULT 0, data DATETIME NOT NULL)");
            // 1.36.0: pedido de chopp à fábrica Kremer pela internet (nuvem); uuid = o mesmo código na nuvem e na fábrica
            st.execute("CREATE TABLE IF NOT EXISTS kremer_pedido_nuvem (" +
                    " uuid CHAR(36) NOT NULL PRIMARY KEY, data DATETIME NOT NULL, usuario VARCHAR(30) NULL," +
                    " resumo VARCHAR(400) NULL, retirada VARCHAR(200) NULL, dados TEXT NOT NULL," +
                    " enviado TINYINT(1) NOT NULL DEFAULT 0, situacao VARCHAR(30) NOT NULL DEFAULT 'NAO_ENVIADO'," +
                    " numero_fabrica VARCHAR(20) NULL, detalhe VARCHAR(400) NULL, atualizado DATETIME NULL," +
                    " KEY idx_kpn_data (data))");
        }
        corrigirColunasFaltantes(c);
        verificado = true;
    }

    /**
     * Se as tabelas foram criadas antes por um script mais antigo (com menos colunas),
     * o CREATE TABLE IF NOT EXISTS não as altera. Aqui cada coluna que faltar é criada.
     */
    private static void corrigirColunasFaltantes(Connection c) throws SQLException {
        String[][] colunas = {
                // tabela, coluna, definição
                {"produto_complemento", "armazem", "VARCHAR(30) NULL"},
                {"produto_complemento", "corredor", "VARCHAR(10) NULL"},
                {"produto_complemento", "prateleira", "VARCHAR(10) NULL"},
                {"produto_complemento", "posicao", "VARCHAR(10) NULL"},
                {"produto_complemento", "obs_local", "VARCHAR(100) NULL"},
                {"produto_complemento", "controla_unidades", "TINYINT(1) NOT NULL DEFAULT 0"},

                {"equipamento_unidade", "controle", "INT NOT NULL DEFAULT 0"},
                {"equipamento_unidade", "identificacao", "VARCHAR(30) NOT NULL DEFAULT ''"},
                {"equipamento_unidade", "status", "VARCHAR(15) NOT NULL DEFAULT 'DISPONIVEL'"},
                {"equipamento_unidade", "cliente_id", "VARCHAR(20) NULL"},
                {"equipamento_unidade", "cliente_nome", "VARCHAR(100) NULL"},
                {"equipamento_unidade", "data_saida", "DATETIME NULL"},
                // 1.10.0: agenda da locacao (opcionais): entrega prevista, dia do evento e retirada prevista
                {"equipamento_unidade", "data_entrega", "DATE NULL"},
                {"equipamento_unidade", "data_evento", "DATE NULL"},
                {"equipamento_unidade", "data_retirada", "DATE NULL"},
                // 1.10.0: o que foi junto com a chopeira (ficha / kit + codigos lidos)
                {"equipamento_unidade", "acompanha", "VARCHAR(600) NULL"},
                {"equipamento_agenda_venda", "obs_kit", "VARCHAR(600) NULL"},
                {"equipamento_unidade", "pedido", "VARCHAR(20) NULL"},
                {"equipamento_unidade", "obs", "VARCHAR(150) NULL"},
                {"equipamento_unidade", "placa_ativo", "VARCHAR(40) NULL"}, // 1.9.4: placa de ativo fixo (patrimônio)
                {"equipamento_unidade", "fornecedor_nome", "VARCHAR(100) NULL"}, // 1.9.4: unidade na fábrica / fornecedor
                {"equipamento_unidade", "data_fornecedor", "DATETIME NULL"},
                {"equipamento_unidade", "proprietario", "VARCHAR(100) NULL"}, // 1.9.4: NULL = nosso; senão, a fábrica dona (emprestado)

                {"equipamento_movimento", "unidade_id", "INT NOT NULL DEFAULT 0"},
                {"equipamento_movimento", "controle", "INT NOT NULL DEFAULT 0"},
                {"equipamento_movimento", "identificacao", "VARCHAR(30) NOT NULL DEFAULT ''"},
                {"equipamento_movimento", "tipo", "VARCHAR(12) NOT NULL DEFAULT ''"},
                {"equipamento_movimento", "cliente_id", "VARCHAR(20) NULL"},
                {"equipamento_movimento", "cliente_nome", "VARCHAR(100) NULL"},
                {"equipamento_movimento", "pedido", "VARCHAR(20) NULL"},
                {"equipamento_movimento", "data", "DATETIME NULL"},
                {"equipamento_movimento", "usuario", "VARCHAR(30) NULL"},
                {"equipamento_movimento", "obs", "VARCHAR(150) NULL"},
        };
        java.util.Set<String> existentes = new HashSet<>();
        try (Statement st = c.createStatement();
             // 1.10.0: confere TODAS as tabelas da lista (antes so 3 - a agenda da venda tentava criar obs_kit de novo)
             ResultSet rs = st.executeQuery("SELECT LOWER(TABLE_NAME), LOWER(COLUMN_NAME) FROM INFORMATION_SCHEMA.COLUMNS " +
                     "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN (" + tabelasDaLista(colunas) + ")")) {
            while (rs.next()) existentes.add(rs.getString(1) + "." + rs.getString(2));
        }
        // cliente_id precisa aceitar o código como texto (script antigo criava como INT)
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT LOWER(TABLE_NAME), LOWER(DATA_TYPE) FROM INFORMATION_SCHEMA.COLUMNS " +
                     "WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'cliente_id' " +
                     "AND TABLE_NAME IN ('equipamento_unidade','equipamento_movimento')")) {
            java.util.List<String> alterar = new java.util.ArrayList<>();
            while (rs.next()) if (!rs.getString(2).contains("char")) alterar.add(rs.getString(1));
            for (String t : alterar) {
                try (Statement st2 = c.createStatement()) {
                    st2.execute("ALTER TABLE " + t + " MODIFY cliente_id VARCHAR(20) NULL");
                }
            }
        }

        try (Statement st = c.createStatement()) {
            for (String[] col : colunas) {
                if (!existentes.contains(col[0] + "." + col[1])) {
                    try {
                        st.execute("ALTER TABLE " + col[0] + " ADD COLUMN " + col[1] + " " + col[2]);
                        System.out.println("[Equipamentos] Coluna criada: " + col[0] + "." + col[1]);
                    } catch (SQLException e) {
                        // 1060 = coluna ja existe: segue (nunca derruba a tela por isso)
                        if (e.getErrorCode() != 1060 && !String.valueOf(e.getMessage()).toLowerCase().contains("duplicate column")) throw e;
                    }
                }
            }
        }
    }

    /** Colunas de estoque existentes em 'produtos' (o cadastro grava as duas: saldo_estoque e estoque). */
    public static synchronized Set<String> colunasEstoque(Connection c) throws SQLException {
        if (colunasEstoque != null) return colunasEstoque;
        Set<String> achadas = new HashSet<>();
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getColumns(c.getCatalog(), null, "produtos", null)) {
            while (rs.next()) {
                String nome = rs.getString("COLUMN_NAME").toLowerCase();
                if (nome.equals("saldo_estoque") || nome.equals("estoque")) achadas.add(nome);
            }
        }
        if (achadas.isEmpty()) achadas.add("saldo_estoque");
        colunasEstoque = achadas;
        return colunasEstoque;
    }

    /** 'tabela1','tabela2'... das colunas a conferir. */
    private static String tabelasDaLista(String[][] colunas) {
        java.util.LinkedHashSet<String> t = new java.util.LinkedHashSet<>();
        for (String[] c : colunas) t.add(c[0].toLowerCase());
        StringBuilder sb = new StringBuilder();
        for (String x : t) sb.append(sb.length() == 0 ? "" : ",").append('\'').append(x).append('\'');
        return sb.toString();
    }
}
