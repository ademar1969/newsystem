package faturamento;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Banco da DEVOLUÇÃO DE COMPRA (NF-e de devolução ao fornecedor).
 *
 *  devolucao_compra       uma linha por NF-e de devolução (número, chave, situação, nota de origem)
 *  devolucao_compra_item  itens devolvidos (quantidade na unidade do fornecedor e na do estoque)
 *
 * As notas de compra vêm da Entrada de NF-e (notas_entrada / notas_entrada_itens).
 * A numeração é a mesma da NF-e (nfce_notas / controle_numeracao).
 */
public class DevolucaoCompraRepository {

    // =====================================================================
    // MODELOS
    // =====================================================================
    /** Nota de compra (Entrada de NF-e). */
    public static class NotaCompra {
        public int id;
        public String chave = "", modelo = "", cnpjFornecedor = "", nomeFornecedor = "", origem = "";
        public int serie, numero;
        public Timestamp emissao, entrada;
        public BigDecimal valorProdutos = BigDecimal.ZERO, valorTotal = BigDecimal.ZERO;
        public int devolucoes;     // NF-e de devolução já autorizadas desta nota
    }

    /** Item da nota de compra, com o que já foi devolvido. */
    public static class ItemCompra {
        public int nItem;
        public String codigoFornecedor = "", descricao = "", ean = "", ncm = "", cfop = "", unidade = "UN";
        public BigDecimal quantidade = BigDecimal.ZERO, valorUnitario = BigDecimal.ZERO, valorTotal = BigDecimal.ZERO;
        public BigDecimal fator = BigDecimal.ONE;          // unidade do fornecedor -> unidade do estoque
        public int idProduto;                              // produtos.controle (0 = não ligado ao cadastro)
        public BigDecimal jaDevolvido = BigDecimal.ZERO;   // na unidade do fornecedor

        public BigDecimal disponivel() {
            BigDecimal d = quantidade.subtract(jaDevolvido);
            return d.signum() < 0 ? BigDecimal.ZERO : d;
        }
    }

    /** Devolução já emitida (para a lista). */
    public static class Devolucao {
        public int id, numero, serie, numeroOrigem, idNotaEntrada;
        public String status = "", chave = "", chaveOrigem = "", fornecedor = "", cnpj = "", motivo = "", pdf = "", motivoDevolucao = "";
        public BigDecimal valor = BigDecimal.ZERO;
        public Timestamp data;
    }

    private Connection conexao() throws SQLException {
        return util.Conexao.getConexao();
    }

    // =====================================================================
    // ESTRUTURA
    // =====================================================================
    private static volatile boolean estruturaOk = false;

    public void garantirEstrutura() throws SQLException {
        if (estruturaOk) return;
        try (Connection c = conexao(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS devolucao_compra ("
                    + " ID_DEV INT AUTO_INCREMENT PRIMARY KEY,"
                    + " ID_NOTA_ENTRADA INT NULL, CHAVE_ORIGEM VARCHAR(44) NULL, NUMERO_ORIGEM INT NULL,"
                    + " CNPJ_FORNECEDOR VARCHAR(14) NULL, NOME_FORNECEDOR VARCHAR(150) NULL,"
                    + " ID_NOTA_CONTROLE INT NULL, NUMERO INT NULL, SERIE INT NULL,"
                    + " STATUS VARCHAR(20) NOT NULL DEFAULT 'PENDENTE', MOTIVO VARCHAR(500) NULL,"
                    + " CHAVE VARCHAR(44) NULL, PROTOCOLO VARCHAR(30) NULL, VALOR_TOTAL DECIMAL(14,2) NULL,"
                    + " MOTIVO_DEVOLUCAO VARCHAR(500) NULL, CAMINHO_PDF VARCHAR(400) NULL, USUARIO VARCHAR(60) NULL,"
                    + " TENTATIVA INT NOT NULL DEFAULT 1, ESTOQUE_BAIXADO TINYINT NOT NULL DEFAULT 0,"
                    + " DATA_CRIACAO DATETIME NULL, DATA_AUTORIZACAO DATETIME NULL,"
                    + " KEY idx_dev_nota (ID_NOTA_ENTRADA), KEY idx_dev_chave_origem (CHAVE_ORIGEM))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS devolucao_compra_item ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, ID_DEV INT NOT NULL, N_ITEM INT NOT NULL,"
                    + " ID_PRODUTO INT NULL, DESCRICAO VARCHAR(200) NULL,"
                    + " QUANTIDADE DECIMAL(15,4) NOT NULL, QTD_ESTOQUE DECIMAL(15,4) NULL, VALOR_TOTAL DECIMAL(14,2) NULL,"
                    + " KEY idx_devi_dev (ID_DEV))");
        }
        estruturaOk = true;
    }

    // =====================================================================
    // NOTAS DE COMPRA
    // =====================================================================
    /** Notas de compra da Entrada de NF-e (mais recentes primeiro), filtradas por fornecedor, CNPJ, número ou chave. */
    public List<NotaCompra> listarNotasCompra(String filtro) throws SQLException {
        garantirEstrutura();
        String f = filtro == null ? "" : filtro.trim();
        String sql = "SELECT n.ID_NOTA_ENTRADA, n.CHAVE, n.MODELO, n.SERIE, n.NUMERO, n.CNPJ_FORNECEDOR, n.NOME_FORNECEDOR, "
                + "n.DATA_EMISSAO, n.DATA_ENTRADA, n.VALOR_PRODUTOS, n.VALOR_TOTAL, n.ORIGEM, "
                + "(SELECT COUNT(*) FROM devolucao_compra d WHERE d.ID_NOTA_ENTRADA = n.ID_NOTA_ENTRADA AND d.STATUS = 'AUTORIZADA') AS DEVS "
                + "FROM notas_entrada n "
                + (f.isEmpty() ? "" : "WHERE n.NOME_FORNECEDOR LIKE ? OR n.CNPJ_FORNECEDOR LIKE ? OR n.CHAVE LIKE ? OR CAST(n.NUMERO AS CHAR) = ? ")
                + "ORDER BY n.DATA_ENTRADA DESC, n.ID_NOTA_ENTRADA DESC LIMIT 500";
        List<NotaCompra> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (!f.isEmpty()) {
                String num = f.replaceAll("\\D", "");
                ps.setString(1, "%" + f + "%");
                ps.setString(2, "%" + (num.isEmpty() ? f : num) + "%");
                ps.setString(3, "%" + (num.isEmpty() ? f : num) + "%");
                ps.setString(4, num.isEmpty() ? "-1" : num);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NotaCompra n = new NotaCompra();
                    n.id = rs.getInt(1);
                    n.chave = nv(rs.getString(2)).trim();
                    n.modelo = nv(rs.getString(3)).trim();
                    n.serie = rs.getInt(4);
                    n.numero = rs.getInt(5);
                    n.cnpjFornecedor = nv(rs.getString(6)).replaceAll("\\D", "");
                    n.nomeFornecedor = nv(rs.getString(7)).trim();
                    n.emissao = util.DataBanco.ler(rs, 8);
                    n.entrada = util.DataBanco.ler(rs, 9);
                    n.valorProdutos = nz(rs.getBigDecimal(10));
                    n.valorTotal = nz(rs.getBigDecimal(11));
                    n.origem = nv(rs.getString(12));
                    n.devolucoes = rs.getInt(13);
                    l.add(n);
                }
            }
        }
        return l;
    }

    /** Itens da nota de compra com a quantidade já devolvida (devoluções AUTORIZADAS ou ainda em andamento). */
    public List<ItemCompra> itensDaNota(int idNotaEntrada) throws SQLException {
        garantirEstrutura();
        Map<Integer, BigDecimal> devolvido = new HashMap<>();
        List<ItemCompra> l = new ArrayList<>();
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT i.N_ITEM, SUM(i.QUANTIDADE) FROM devolucao_compra_item i JOIN devolucao_compra d ON d.ID_DEV = i.ID_DEV "
                            + "WHERE d.ID_NOTA_ENTRADA = ? AND d.STATUS IN ('AUTORIZADA','PENDENTE','SEM_RESPOSTA','VERIFICAR','PEDIDO') "
                            + "GROUP BY i.N_ITEM")) {
                ps.setInt(1, idNotaEntrada);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) devolvido.put(rs.getInt(1), nz(rs.getBigDecimal(2)));
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT N_ITEM, CODIGO_FORNECEDOR, DESCRICAO, EAN, NCM, CFOP, UNIDADE, QUANTIDADE, VALOR_UNITARIO, "
                            + "VALOR_TOTAL, FATOR, ID_PRODUTO FROM notas_entrada_itens WHERE ID_NOTA_ENTRADA = ? ORDER BY N_ITEM")) {
                ps.setInt(1, idNotaEntrada);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ItemCompra it = new ItemCompra();
                        it.nItem = rs.getInt(1);
                        it.codigoFornecedor = nv(rs.getString(2)).trim();
                        it.descricao = nv(rs.getString(3)).trim();
                        it.ean = nv(rs.getString(4)).trim();
                        it.ncm = nv(rs.getString(5)).replaceAll("\\D", "");
                        it.cfop = nv(rs.getString(6)).replaceAll("\\D", "");
                        it.unidade = nv(rs.getString(7)).trim().isEmpty() ? "UN" : rs.getString(7).trim();
                        it.quantidade = nz(rs.getBigDecimal(8));
                        it.valorUnitario = nz(rs.getBigDecimal(9));
                        it.valorTotal = nz(rs.getBigDecimal(10));
                        BigDecimal fat = rs.getBigDecimal(11);
                        it.fator = fat == null || fat.signum() <= 0 ? BigDecimal.ONE : fat;
                        it.idProduto = rs.getInt(12);
                        it.jaDevolvido = devolvido.getOrDefault(it.nItem, BigDecimal.ZERO);
                        l.add(it);
                    }
                }
            }
        }
        return l;
    }

    /** Fornecedor (cadastro de fornecedores) no formato do destinatário da NF-e. Null se não estiver cadastrado. */
    public fiscal.DestinatarioNfe fornecedor(String cnpj) throws SQLException {
        String doc = cnpj == null ? "" : cnpj.replaceAll("\\D", "");
        if (doc.isEmpty()) return null;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT razao_social, ie, endereco, numero, complemento, bairro, cod_municipio, cidade, uf, cep, telefone, email "
                        + "FROM fornecedores WHERE REPLACE(REPLACE(REPLACE(cnpj,'.',''),'/',''),'-','') = ? LIMIT 1")) {
            ps.setString(1, doc);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                fiscal.DestinatarioNfe d = new fiscal.DestinatarioNfe();
                d.cpfCnpj = doc;
                d.nome = nv(rs.getString(1)).trim();
                d.ie = nv(rs.getString(2)).trim();
                d.logradouro = nv(rs.getString(3)).trim();
                d.numero = nv(rs.getString(4)).trim();
                d.complemento = nv(rs.getString(5)).trim();
                d.bairro = nv(rs.getString(6)).trim();
                d.codigoMunicipio = nv(rs.getString(7)).replaceAll("\\D", "");
                d.municipio = nv(rs.getString(8)).trim();
                d.uf = nv(rs.getString(9)).trim().toUpperCase();
                d.cep = nv(rs.getString(10)).replaceAll("\\D", "");
                d.telefone = nv(rs.getString(11)).trim();
                d.email = nv(rs.getString(12)).trim();
                return d;
            }
        }
    }

    // =====================================================================
    // GRAVAÇÃO
    // =====================================================================
    /** Item escolhido para devolver. */
    public static class ItemDevolvido {
        public ItemCompra origem;
        public BigDecimal quantidade = BigDecimal.ZERO;   // na unidade do fornecedor
        public String cfop = "";

        public BigDecimal valorTotal() {
            return quantidade.multiply(origem.valorUnitario).setScale(2, RoundingMode.HALF_UP);
        }

        public BigDecimal qtdEstoque() {
            return quantidade.multiply(origem.fator).setScale(4, RoundingMode.HALF_UP);
        }
    }

    /** Cria a devolução PENDENTE (com o número reservado) e grava os itens. Devolve o ID_DEV. */
    public int criar(NotaCompra n, int idNotaControle, int numero, int serie, String cnpj, String nome,
                     List<ItemDevolvido> itens, BigDecimal total, String motivo, String usuario) throws SQLException {
        garantirEstrutura();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int id;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO devolucao_compra (ID_NOTA_ENTRADA, CHAVE_ORIGEM, NUMERO_ORIGEM, CNPJ_FORNECEDOR, NOME_FORNECEDOR, "
                                + "ID_NOTA_CONTROLE, NUMERO, SERIE, STATUS, VALOR_TOTAL, MOTIVO_DEVOLUCAO, USUARIO, DATA_CRIACAO) "
                                + "VALUES (?,?,?,?,?,?,?,?,'PENDENTE',?,?,?,NOW())", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, n.id);
                    ps.setString(2, n.chave);
                    ps.setInt(3, n.numero);
                    ps.setString(4, cnpj);
                    ps.setString(5, corta(nome, 150));
                    ps.setInt(6, idNotaControle);
                    ps.setInt(7, numero);
                    ps.setInt(8, serie);
                    ps.setBigDecimal(9, total);
                    ps.setString(10, corta(motivo, 500));
                    ps.setString(11, corta(usuario, 60));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); id = rs.getInt(1); }
                }
                gravarItens(c, id, itens);
                c.commit();
                return id;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Nova tentativa do mesmo número: troca os itens (o usuário pode ter corrigido as quantidades). */
    public void atualizarItens(int idDev, List<ItemDevolvido> itens, BigDecimal total, String motivo) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM devolucao_compra_item WHERE ID_DEV = ?")) {
                    ps.setInt(1, idDev);
                    ps.executeUpdate();
                }
                gravarItens(c, idDev, itens);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE devolucao_compra SET VALOR_TOTAL=?, MOTIVO_DEVOLUCAO=? WHERE ID_DEV=?")) {
                    ps.setBigDecimal(1, total);
                    ps.setString(2, corta(motivo, 500));
                    ps.setInt(3, idDev);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private void gravarItens(Connection c, int idDev, List<ItemDevolvido> itens) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO devolucao_compra_item (ID_DEV, N_ITEM, ID_PRODUTO, DESCRICAO, QUANTIDADE, QTD_ESTOQUE, VALOR_TOTAL) "
                        + "VALUES (?,?,?,?,?,?,?)")) {
            for (ItemDevolvido it : itens) {
                ps.setInt(1, idDev);
                ps.setInt(2, it.origem.nItem);
                if (it.origem.idProduto > 0) ps.setInt(3, it.origem.idProduto); else ps.setNull(3, Types.INTEGER);
                ps.setString(4, corta(it.origem.descricao, 200));
                ps.setBigDecimal(5, it.quantidade);
                ps.setBigDecimal(6, it.qtdEstoque());
                ps.setBigDecimal(7, it.valorTotal());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Situação da tentativa (rejeitada, sem resposta...) na devolução e na numeração. */
    public void atualizarSituacao(int idDev, int idNotaControle, String status, String motivo, int tentativa) throws SQLException {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE devolucao_compra SET STATUS=?, MOTIVO=?, TENTATIVA=? WHERE ID_DEV=?")) {
                ps.setString(1, status);
                ps.setString(2, corta(motivo, 500));
                ps.setInt(3, tentativa);
                ps.setInt(4, idDev);
                ps.executeUpdate();
            }
            if (idNotaControle > 0) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE nfce_notas SET STATUS=?, MOTIVO=? WHERE ID_NOTA=?")) {
                    ps.setString(1, status);
                    ps.setString(2, corta(motivo, 500));
                    ps.setInt(3, idNotaControle);
                    ps.executeUpdate();
                }
            }
        }
    }

    /**
     * NF-e de devolução AUTORIZADA, numa transação só: grava chave/protocolo na devolução e na numeração
     * e BAIXA o estoque dos produtos devolvidos (com o movimento na ficha Kardex).
     * Devolve a lista de itens que não tinham produto ligado (estoque não baixado).
     */
    public List<String> confirmarAutorizacao(int idDev, int idNotaControle, String chave, String protocolo, String motivo,
                                             String caminhoPdf, BigDecimal total, List<ItemDevolvido> itens,
                                             String docKardex, String fornecedor, String usuario) throws SQLException {
        return confirmarAutorizacao(idDev, idNotaControle, chave, protocolo, motivo, caminhoPdf, total, itens, docKardex,
                fornecedor, usuario, 0);
    }

    /**
     * 1.35.0: idPedido > 0 = a nota fatura um PEDIDO DE DEVOLUÇÃO que já tirou do estoque: o estoque não baixa de novo
     * e o pedido fica FATURADO (se o pedido tiver sido cancelado nesse meio tempo, baixa normalmente).
     */
    public List<String> confirmarAutorizacao(int idDev, int idNotaControle, String chave, String protocolo, String motivo,
                                             String caminhoPdf, BigDecimal total, List<ItemDevolvido> itens,
                                             String docKardex, String fornecedor, String usuario, int idPedido) throws SQLException {
        List<String> semProduto = new ArrayList<>();
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                boolean estoqueJaBaixado = false;
                if (idPedido > 0) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT STATUS, ESTOQUE_BAIXADO FROM devolucao_compra WHERE ID_DEV = ? FOR UPDATE")) {
                        ps.setInt(1, idPedido);
                        try (ResultSet rs = ps.executeQuery()) {
                            estoqueJaBaixado = rs.next() && "PEDIDO".equals(rs.getString(1)) && rs.getInt(2) == 1;
                        }
                    }
                    if (estoqueJaBaixado) {
                        try (PreparedStatement ps = c.prepareStatement("UPDATE devolucao_compra SET STATUS='FATURADO', CHAVE=?, "
                                + "MOTIVO=?, DATA_AUTORIZACAO=NOW() WHERE ID_DEV=?")) {
                            ps.setString(1, chave);
                            ps.setString(2, corta("Faturado na " + docKardex, 500));
                            ps.setInt(3, idPedido);
                            ps.executeUpdate();
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE devolucao_compra SET STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, MOTIVO=?, CAMINHO_PDF=?, "
                                + "VALOR_TOTAL=?, DATA_AUTORIZACAO=NOW(), ESTOQUE_BAIXADO=1 WHERE ID_DEV=?")) {
                    ps.setString(1, chave);
                    ps.setString(2, protocolo);
                    ps.setString(3, corta(motivo, 500));
                    ps.setString(4, caminhoPdf);
                    ps.setBigDecimal(5, total);
                    ps.setInt(6, idDev);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE nfce_notas SET STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, MOTIVO=?, CAMINHO_PDF=?, "
                                + "VALOR_TOTAL=?, FORMA_PAGAMENTO='DEVOLUCAO COMPRA' WHERE ID_NOTA=?")) {
                    ps.setString(1, chave);
                    ps.setString(2, protocolo);
                    ps.setString(3, corta(motivo, 500));
                    ps.setString(4, caminhoPdf);
                    ps.setBigDecimal(5, total);
                    ps.setInt(6, idNotaControle);
                    ps.executeUpdate();
                }
                if (estoqueJaBaixado) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE devolucao_compra SET ESTOQUE_BAIXADO=0 WHERE ID_DEV=?")) {
                        ps.setInt(1, idDev);   // quem baixou foi o pedido
                        ps.executeUpdate();
                    }
                } else {
                    semProduto.addAll(baixarEstoque(c, itens, docKardex, fornecedor, usuario));
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
        return semProduto;
    }

    /** Tira do estoque a quantidade devolvida (na unidade do estoque), com o movimento na ficha Kardex. Devolve os itens sem produto. */
    private static List<String> baixarEstoque(Connection c, List<ItemDevolvido> itens, String docKardex, String fornecedor,
                                              String usuario) throws SQLException {
        List<String> semProduto = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE produtos SET estoque = COALESCE(estoque,0) - ?, saldo_estoque = COALESCE(saldo_estoque,0) - ? "
                        + "WHERE controle = ?")) {
            for (ItemDevolvido it : itens) {
                if (it.origem.idProduto <= 0) { semProduto.add(it.origem.descricao); continue; }
                double q = it.qtdEstoque().doubleValue();
                ps.setDouble(1, q);
                ps.setDouble(2, q);
                ps.setInt(3, it.origem.idProduto);
                ps.executeUpdate();
                estoque.Kardex.registrar(c, it.origem.idProduto, -q, estoque.Kardex.SAIDA_DEVOLUCAO_FORNECEDOR,
                        estoque.Kardex.info().doc(docKardex).pessoa(fornecedor).usuario(usuario).origem("Faturamento"));
            }
        }
        return semProduto;
    }

    // =====================================================================
    // 1.35.0: PEDIDO DE DEVOLUÇÃO (tira do estoque agora, a NF-e sai depois)
    // =====================================================================
    /**
     * Lança o pedido de devolução: grava os itens com STATUS 'PEDIDO' e TIRA DO ESTOQUE na hora (Kardex "devolução ao
     * fornecedor"). A NF-e de devolução é emitida depois, a partir do pedido, sem baixar o estoque de novo.
     * Devolve o ID do pedido; os itens sem produto ligado (estoque não baixado) vão para semProduto.
     */
    public int lancarPedido(NotaCompra n, List<ItemDevolvido> itens, BigDecimal total, String motivo, String usuario,
                            List<String> semProduto) throws SQLException {
        garantirEstrutura();
        if (itens == null || itens.isEmpty()) throw new SQLException("Marque pelo menos um item.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int id;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO devolucao_compra (ID_NOTA_ENTRADA, CHAVE_ORIGEM, NUMERO_ORIGEM, CNPJ_FORNECEDOR, NOME_FORNECEDOR, "
                                + "STATUS, VALOR_TOTAL, MOTIVO_DEVOLUCAO, USUARIO, DATA_CRIACAO, ESTOQUE_BAIXADO) "
                                + "VALUES (?,?,?,?,?,'PEDIDO',?,?,?,NOW(),1)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, n.id);
                    ps.setString(2, n.chave);
                    ps.setInt(3, n.numero);
                    ps.setString(4, n.cnpjFornecedor);
                    ps.setString(5, corta(n.nomeFornecedor, 150));
                    ps.setBigDecimal(6, total);
                    ps.setString(7, corta(motivo, 500));
                    ps.setString(8, corta(usuario, 60));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); id = rs.getInt(1); }
                }
                gravarItens(c, id, itens);
                List<String> sem = baixarEstoque(c, itens, "PEDIDO DEVOLUCAO " + id + " (REF. NF-e " + n.numero + ")",
                        n.nomeFornecedor, usuario);
                c.commit();
                if (semProduto != null) semProduto.addAll(sem);
                return id;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Pedidos de devolução ainda sem NF-e (estoque já baixado). */
    public List<Devolucao> listarPedidos() throws SQLException {
        List<Devolucao> l = new ArrayList<>();
        for (Devolucao d : listarDevolucoes()) if ("PEDIDO".equals(d.status)) l.add(d);
        return l;
    }

    /** Itens do pedido: N_ITEM da nota de compra -> quantidade (unidade do fornecedor). */
    public Map<Integer, BigDecimal> itensDoPedido(int idPedido) throws SQLException {
        Map<Integer, BigDecimal> m = new HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT N_ITEM, SUM(QUANTIDADE) FROM devolucao_compra_item WHERE ID_DEV = ? GROUP BY N_ITEM")) {
            ps.setInt(1, idPedido);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put(rs.getInt(1), nz(rs.getBigDecimal(2)));
            }
        }
        return m;
    }

    /** Cancela o pedido de devolução (ainda sem NF-e): a mercadoria VOLTA para o estoque. */
    public void cancelarPedido(int idPedido, String motivo, String usuario) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                String fornecedor;
                int numeroOrigem;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT STATUS, ESTOQUE_BAIXADO, NOME_FORNECEDOR, NUMERO_ORIGEM FROM devolucao_compra WHERE ID_DEV = ? FOR UPDATE")) {
                    ps.setInt(1, idPedido);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("Pedido de devolução " + idPedido + " não encontrado.");
                        if (!"PEDIDO".equals(rs.getString(1)))
                            throw new SQLException("O pedido " + idPedido + " está " + rs.getString(1) + ": não pode ser cancelado.");
                        fornecedor = nv(rs.getString(3));
                        numeroOrigem = rs.getInt(4);
                        if (rs.getInt(2) != 1) fornecedor = null;   // não tinha baixado: nada a devolver ao estoque
                    }
                }
                if (fornecedor != null) {
                    String doc = "CANCEL. PEDIDO DEVOLUCAO " + idPedido + " (REF. NF-e " + numeroOrigem + ")";
                    try (PreparedStatement sel = c.prepareStatement(
                            "SELECT ID_PRODUTO, QTD_ESTOQUE FROM devolucao_compra_item WHERE ID_DEV = ? AND ID_PRODUTO IS NOT NULL");
                         PreparedStatement up = c.prepareStatement(
                                 "UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, saldo_estoque = COALESCE(saldo_estoque,0) + ? "
                                         + "WHERE controle = ?")) {
                        sel.setInt(1, idPedido);
                        try (ResultSet rs = sel.executeQuery()) {
                            while (rs.next()) {
                                int prod = rs.getInt(1);
                                double q = nz(rs.getBigDecimal(2)).doubleValue();
                                if (prod <= 0 || q == 0) continue;
                                up.setDouble(1, q);
                                up.setDouble(2, q);
                                up.setInt(3, prod);
                                up.executeUpdate();
                                estoque.Kardex.registrar(c, prod, q, estoque.Kardex.AJUSTE_ENTRADA, estoque.Kardex.info().doc(doc)
                                        .pessoa(fornecedor).usuario(usuario).motivo(motivo).origem("Faturamento"));
                            }
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE devolucao_compra SET STATUS='CANCELADO', ESTOQUE_BAIXADO=0, "
                        + "MOTIVO=? WHERE ID_DEV=?")) {
                    ps.setString(1, corta("Pedido cancelado por " + usuario + ": " + nv(motivo), 500));
                    ps.setInt(2, idPedido);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Devoluções emitidas (mais recentes primeiro). */
    public List<Devolucao> listarDevolucoes() throws SQLException {
        garantirEstrutura();
        List<Devolucao> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT ID_DEV, NUMERO, SERIE, STATUS, CHAVE, CHAVE_ORIGEM, NUMERO_ORIGEM, NOME_FORNECEDOR, CNPJ_FORNECEDOR, "
                        + "VALOR_TOTAL, COALESCE(DATA_AUTORIZACAO, DATA_CRIACAO), MOTIVO, CAMINHO_PDF, ID_NOTA_ENTRADA, MOTIVO_DEVOLUCAO FROM devolucao_compra "
                        + "ORDER BY ID_DEV DESC LIMIT 300");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Devolucao d = new Devolucao();
                d.id = rs.getInt(1);
                d.numero = rs.getInt(2);
                d.serie = rs.getInt(3);
                d.status = nv(rs.getString(4));
                d.chave = nv(rs.getString(5));
                d.chaveOrigem = nv(rs.getString(6));
                d.numeroOrigem = rs.getInt(7);
                d.fornecedor = nv(rs.getString(8));
                d.cnpj = nv(rs.getString(9));
                d.valor = nz(rs.getBigDecimal(10));
                d.data = util.DataBanco.ler(rs, 11);
                d.motivo = nv(rs.getString(12));
                d.pdf = nv(rs.getString(13));
                d.idNotaEntrada = rs.getInt(14);
                d.motivoDevolucao = nv(rs.getString(15));
                l.add(d);
            }
        }
        return l;
    }

    // ---------------------------------------------------------------------
    static String nv(String s) { return s == null ? "" : s; }

    static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }

    static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
