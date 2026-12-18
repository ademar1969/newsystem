package fiscal;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Todo o acesso ao MySQL usado pela emissao da NFC-e. */
public class NfceRepository {

    private Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        return c;
    }

    /**
     * Itens da pre-venda em aberto do cliente, com NCM/CFOP da tabela produtos.
     *
     * Tenta primeiro filtrando pelo IP do terminal. Se nao achar nada (o PDV pode gravar
     * o IP de outro jeito), busca sem o IP, desde que todos os itens sejam de UM unico terminal.
     * Se ainda assim nao achar, a mensagem de erro mostra o que existe na pre_vendas para o cliente.
     */
    public List<ItemNfce> carregarItens(int codCliente, String ipTerminal) throws Exception {
        boolean temIp = ipTerminal != null && !ipTerminal.trim().isEmpty();
        List<ItemNfce> itens = temIp ? consultarItens(codCliente, ipTerminal.trim()) : new ArrayList<>();
        if (!itens.isEmpty()) return itens;

        List<String> ips = new ArrayList<>();
        itens = consultarItens(codCliente, null, ips);
        if (itens.isEmpty()) {
            throw new Exception("Nenhum item em aberto encontrado na pre_vendas para o cliente " + codCliente
                    + (temIp ? " (terminal " + ipTerminal.trim() + ")" : "") + ".\n\n" + diagnostico(codCliente));
        }
        if (ips.size() > 1) {
            throw new Exception("O cliente " + codCliente + " tem itens em aberto em mais de um terminal " + ips
                    + ".\nPara nao misturar vendas, ajuste a chave TERMINAL do emitente.properties para o IP"
                    + " que o PDV grava em pre_vendas.IP_TERMINAL.");
        }
        return itens;
    }

    private List<ItemNfce> consultarItens(int codCliente, String ip) throws Exception {
        return consultarItens(codCliente, ip, new ArrayList<>());
    }

    private List<ItemNfce> consultarItens(int codCliente, String ip, List<String> ipsEncontrados) throws Exception {
        boolean filtraLoja = !ConfigFiscal.LOJA.isEmpty();
        boolean filtraIp = ip != null;

        String sql = "SELECT pv.ID_PRE_VENDA, pv.COD_PRODUTO, pv.QUANTIDADE, pv.PRECO_UNITARIO, pv.VALOR_TOTAL, pv.IP_TERMINAL, pv.TIPO_ITEM, "
                + " COALESCE(NULLIF(TRIM(pv.DESCRICAO),''), NULLIF(TRIM(pv.PRODUTO),''), p.descricao) AS DESCR, "
                + " pv.UNIDADE AS UNID_PV, p.unidade AS UNID_PROD, "
                + " p.controle AS PROD_ID, p.codigo_produto AS COD_CADASTRO, p.ncm, p.cfop "
                + "FROM pre_vendas pv "
                // O PDV grava em COD_PRODUTO o produtos.controle. Se nao achar, tenta pelo codigo_produto.
                + "LEFT JOIN produtos p ON p.controle = COALESCE("
                + "     (SELECT p1.controle FROM produtos p1 WHERE p1.controle = pv.COD_PRODUTO"
                + (filtraLoja ? " AND p1.loja = ?" : "") + "), "
                + "     (SELECT MIN(p2.controle) FROM produtos p2 WHERE p2.codigo_produto = pv.COD_PRODUTO"
                + (filtraLoja ? " AND p2.loja = ?" : "") + ")"
                // 1.31.1: produto com outro codigo de loja (o PDV e o app vendem): acha o cadastro dele mesmo assim
                + (filtraLoja ? ", (SELECT p3.controle FROM produtos p3 WHERE p3.controle = pv.COD_PRODUTO)"
                        + ", (SELECT MIN(p4.controle) FROM produtos p4 WHERE p4.codigo_produto = pv.COD_PRODUTO)" : "") + ") "
                + "WHERE pv.COD_CLIENTE = ? AND TRIM(pv.STATUS) IN ('EM_DIGITACAO','PENDENTE') "
                + (filtraIp ? "AND TRIM(pv.IP_TERMINAL) = ? " : "")
                + "ORDER BY pv.ID_PRE_VENDA";

        List<ItemNfce> itens = new ArrayList<>();
        try (Connection c0 = conexao()) { ItemEspecial.garantirColunas(c0); }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (filtraLoja) {
                ps.setInt(i++, Integer.parseInt(ConfigFiscal.LOJA));
                ps.setInt(i++, Integer.parseInt(ConfigFiscal.LOJA));
            }
            ps.setInt(i++, codCliente);
            if (filtraIp) ps.setString(i, ip);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemNfce it = new ItemNfce();
                    it.idPreVenda = rs.getInt("ID_PRE_VENDA");
                    it.codProduto = rs.getLong("COD_PRODUTO");
                    it.quantidade = rs.getBigDecimal("QUANTIDADE");
                    it.valorUnitario = rs.getBigDecimal("PRECO_UNITARIO");
                    it.valorTotal = rs.getBigDecimal("VALOR_TOTAL");
                    it.descricao = rs.getString("DESCR");
                    it.unidade = unidadeValida(rs.getString("UNID_PROD"), rs.getString("UNID_PV"));
                    it.produtoCadastrado = rs.getObject("PROD_ID") != null;
                    it.idProduto = it.produtoCadastrado ? rs.getInt("PROD_ID") : 0;
                    it.codigoProdutoCadastro = nv(rs.getString("COD_CADASTRO"));
                    it.ncm = ConfigFiscal.somenteNumeros(rs.getString("ncm"));
                    it.cfop = ConfigFiscal.somenteNumeros(rs.getString("cfop"));
                    it.tipoEspecial = ItemEspecial.normalizar(rs.getString("TIPO_ITEM"));
                    itens.add(it);
                    String ipItem = rs.getString("IP_TERMINAL") == null ? "" : rs.getString("IP_TERMINAL").trim();
                    if (!ipsEncontrados.contains(ipItem)) ipsEncontrados.add(ipItem);
                }
            }
        }
        return itens;
    }

    // =====================================================================
    // PEDIDO FINALIZADO (tabelas vendas / itens_venda) - emissao depois da venda
    // =====================================================================
    /** Itens de um pedido ja finalizado (itens_venda), com os dados fiscais do produto. */
    public List<ItemNfce> carregarItensDaVenda(long idVenda) throws Exception {
        boolean filtraLoja = !ConfigFiscal.LOJA.isEmpty();
        try (Connection c0 = conexao()) { ItemEspecial.garantirColunas(c0); }
        String sql = "SELECT i.codigo_produto AS COD, i.quantidade, i.valor_unitario, i.valor_total, i.tipo_item, "
                + " p.descricao AS DESCR, p.unidade AS UNID_PROD, p.controle AS PROD_ID, p.codigo_produto AS COD_CADASTRO, p.ncm, p.cfop "
                + "FROM itens_venda i "
                + "LEFT JOIN produtos p ON p.controle = COALESCE("
                + "     (SELECT p1.controle FROM produtos p1 WHERE p1.controle = CAST(i.codigo_produto AS UNSIGNED)"
                + (filtraLoja ? " AND p1.loja = ?" : "") + "), "
                + "     (SELECT MIN(p2.controle) FROM produtos p2 WHERE p2.codigo_produto = i.codigo_produto"
                + (filtraLoja ? " AND p2.loja = ?" : "") + ")"
                // 1.31.1: produto com outro codigo de loja: acha o cadastro dele mesmo assim
                + (filtraLoja ? ", (SELECT p3.controle FROM produtos p3 WHERE p3.controle = CAST(i.codigo_produto AS UNSIGNED))"
                        + ", (SELECT MIN(p4.controle) FROM produtos p4 WHERE p4.codigo_produto = i.codigo_produto)" : "") + ") "
                + "WHERE i.venda_id = ? ORDER BY i.id";
        List<ItemNfce> itens = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (filtraLoja) {
                ps.setInt(i++, Integer.parseInt(ConfigFiscal.LOJA));
                ps.setInt(i++, Integer.parseInt(ConfigFiscal.LOJA));
            }
            ps.setLong(i, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemNfce it = new ItemNfce();
                    it.idPreVenda = 0; // nao veio da pre_vendas
                    String cod = rs.getString("COD") == null ? "" : rs.getString("COD").trim();
                    try { it.codProduto = Long.parseLong(cod.replaceAll("[^0-9]", "")); } catch (Exception e) { it.codProduto = 0; }
                    it.quantidade = rs.getBigDecimal("quantidade");
                    it.valorUnitario = rs.getBigDecimal("valor_unitario");
                    it.valorTotal = rs.getBigDecimal("valor_total") == null ? null
                            : rs.getBigDecimal("valor_total").setScale(2, java.math.RoundingMode.HALF_UP);
                    it.descricao = rs.getString("DESCR") == null ? "PRODUTO " + cod : rs.getString("DESCR");
                    it.unidade = unidadeValida(rs.getString("UNID_PROD"), null);
                    it.produtoCadastrado = rs.getObject("PROD_ID") != null;
                    it.idProduto = it.produtoCadastrado ? rs.getInt("PROD_ID") : 0;
                    it.codigoProdutoCadastro = nv(rs.getString("COD_CADASTRO"));
                    it.ncm = ConfigFiscal.somenteNumeros(rs.getString("ncm"));
                    it.cfop = ConfigFiscal.somenteNumeros(rs.getString("cfop"));
                    it.tipoEspecial = ItemEspecial.normalizar(rs.getString("tipo_item"));
                    itens.add(it);
                }
            }
        }
        if (itens.isEmpty()) throw new Exception("O pedido " + idVenda + " nao tem itens na tabela itens_venda.");
        return itens;
    }

    /** Liga o documento fiscal emitido pelo painel de Pedidos Finalizados ao pedido (vendas). */
    public void registrarVinculoVenda(long idVenda, String modelo, int serie, int numero, String chave, int idPedidoFiscal) {
        try (Connection c = conexao()) {
            garantirTabelaVinculo(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO venda_documento_fiscal (venda_id, modelo, serie, numero, chave, id_pedido_fiscal) VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, idVenda);
                ps.setString(2, modelo);
                ps.setInt(3, serie);
                ps.setInt(4, numero);
                ps.setString(5, chave);
                ps.setInt(6, idPedidoFiscal);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            System.err.println("[Fiscal] Nao foi possivel ligar a nota ao pedido " + idVenda + ": " + e.getMessage());
        }
    }

    /** Documentos (NFC-e / NF-e) ja emitidos para o pedido pelo painel de Pedidos Finalizados. */
    public List<String> documentosDaVenda(long idVenda) {
        List<String> docs = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirTabelaVinculo(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT modelo, numero, chave FROM venda_documento_fiscal WHERE venda_id = ? ORDER BY id")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        docs.add(("55".equals(rs.getString(1)) ? "NF-e " : "NFC-e ") + rs.getInt(2)
                                + " (chave " + rs.getString(3) + ")");
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[Fiscal] venda_documento_fiscal: " + e.getMessage());
        }
        return docs;
    }

    public static void garantirTabelaVinculo(Connection c) throws java.sql.SQLException {
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS venda_documento_fiscal ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, venda_id BIGINT NOT NULL,"
                    + " modelo CHAR(2) NOT NULL, serie INT NULL, numero INT NOT NULL, chave CHAR(44) NULL,"
                    + " id_pedido_fiscal INT NULL, data_emissao DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " KEY idx_vdf_venda (venda_id), KEY idx_vdf_chave (chave))");
        }
    }

    /**
     * Unidade comercial: prefere a do cadastro do produto. A da pre_vendas so e usada
     * se for realmente uma unidade (o PDV grava o preco de tabela nessa coluna, ex.: "10,02").
     * Unidade valida: 1 a 6 caracteres, letras/numeros, com pelo menos uma letra (UN, PC, KG, M2, CX10...).
     */
    static String unidadeValida(String doProduto, String daPreVenda) {
        for (String u : new String[]{doProduto, daPreVenda}) {
            if (u == null) continue;
            String t = u.trim().toUpperCase();
            if (t.matches("[A-Z0-9]{1,6}") && t.matches(".*[A-Z].*")) return t;
        }
        return "UN";
    }

    /** Resumo do que existe na pre_vendas para o cliente (para a mensagem de erro). */
    public String diagnostico(int codCliente) {
        StringBuilder sb = new StringBuilder("Situacao na pre_vendas para o cliente " + codCliente + ":\n");
        String sql = "SELECT COALESCE(TRIM(STATUS),'(vazio)') AS ST, COALESCE(TRIM(IP_TERMINAL),'(vazio)') AS IP, COUNT(*) AS QTD "
                + "FROM pre_vendas WHERE COD_CLIENTE = ? GROUP BY 1, 2 ORDER BY 1, 2";
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, codCliente);
            try (ResultSet rs = ps.executeQuery()) {
                int linhas = 0;
                while (rs.next()) {
                    sb.append("  - status ").append(rs.getString("ST")).append(" | terminal ")
                            .append(rs.getString("IP")).append(" | ").append(rs.getInt("QTD")).append(" item(ns)\n");
                    linhas++;
                }
                if (linhas == 0) {
                    sb.append("  (nenhum registro). Os itens da venda nao estao gravados na pre_vendas\n")
                      .append("  com este codigo de cliente - o PDV pode estar usando outro codigo ou mantendo os itens so na tela.");
                } else {
                    sb.append("Sao considerados em aberto apenas os status EM_DIGITACAO e PENDENTE.");
                }
            }
        } catch (Exception e) {
            sb.append("  (nao foi possivel consultar: ").append(e.getMessage()).append(")");
        }
        return sb.toString();
    }

    /** Proximo numero de NFC-e previsto (apenas consulta, nao reserva). */
    public int proximoNumeroPrevisto() throws Exception {
        return proximoNumeroPrevisto("65", ConfigFiscal.SERIE);
    }

    /** Proximo numero previsto para o modelo (65 NFC-e / 55 NF-e) e serie (mesma regra do reservarNumero). */
    public int proximoNumeroPrevisto(String modelo, int serie) throws Exception {
        try (Connection c = conexao()) {
            int ultimo;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT ULTIMO_NUMERO FROM controle_numeracao WHERE MODELO=? AND SERIE=?")) {
                ps.setString(1, modelo);
                ps.setInt(2, serie);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return 0;
                    ultimo = rs.getInt(1);
                }
            }
            try {
                // 1) numero rejeitado ate o ULTIMO_NUMERO (sera reaproveitado)
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT MIN(NUMERO) FROM nfce_notas WHERE MODELO=? AND SERIE=? AND STATUS='REJEITADA' AND NUMERO<=?")) {
                    ps.setString(1, modelo);
                    ps.setInt(2, serie);
                    ps.setInt(3, ultimo);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getInt(1) > 0) return rs.getInt(1);
                    }
                }
                // 2) proximo livre, pulando os ja gravados
                return proximoLivre(c, modelo, serie, ultimo, false)[0];
            } catch (Exception tabelaAindaNaoExiste) {
                return ultimo + 1;
            }
        }
    }

    /**
     * Primeiro numero acima de 'ultimo' que pode ser usado: PULA os numeros ja gravados na
     * nfce_notas (autorizadas, canceladas, inutilizadas, inativas, em aberto...). Um numero
     * REJEITADO encontrado no caminho e reaproveitado.
     * Retorna {NUMERO, ID_NOTA rejeitada (0 = numero livre), TENTATIVA}.
     * Necessario quando a sequencia volta (ex.: ULTIMO_NUMERO 693 com 698/699 ja gravados:
     * usa 694..697 e depois pula para 700).
     */
    private static int[] proximoLivre(Connection c, String modelo, int serie, int ultimo, boolean travar) throws SQLException {
        return proximoLivre(c, modelo, serie, ultimo, travar, java.util.Collections.<Integer>emptySet());
    }

    /** @param naoReusar ID_NOTA rejeitados que nao podem ser reaproveitados (chave enviada e situacao na SEFAZ nao confirmada) */
    private static int[] proximoLivre(Connection c, String modelo, int serie, int ultimo, boolean travar,
                                      java.util.Set<Integer> naoReusar) throws SQLException {
        int numero = ultimo + 1;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT NUMERO, STATUS, ID_NOTA, TENTATIVA FROM nfce_notas WHERE MODELO=? AND SERIE=? AND NUMERO>? "
                        + "ORDER BY NUMERO" + (travar ? " FOR UPDATE" : ""))) {
            ps.setString(1, modelo);
            ps.setInt(2, serie);
            ps.setInt(3, ultimo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int n = rs.getInt(1);
                    if (n > numero) break;                       // achou um buraco: numero esta livre
                    String st = rs.getString(2) == null ? "" : rs.getString(2).trim();
                    if ("REJEITADA".equalsIgnoreCase(st) && !naoReusar.contains(rs.getInt(3))) return new int[]{n, rs.getInt(3), rs.getInt(4)};
                    numero = n + 1;                              // ja usado: pula
                }
            }
        }
        return new int[]{numero, 0, 0};
    }

    /** Grava o NCM no cadastro do produto (usado quando o produto esta sem NCM). */
    public void atualizarNcm(int controleProduto, String ncm) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE produtos SET ncm = ? WHERE controle = ?")) {
            ps.setString(1, ncm);
            ps.setInt(2, controleProduto);
            ps.executeUpdate();
        }
    }

    private static boolean estruturaConferida = false;

    /**
     * Cria o que faltar no banco (so na primeira emissao de cada execucao):
     * tabela nfce_notas, tabela controle_numeracao e coluna pre_vendas.ID_PEDIDO.
     * Nunca altera a tabela notas_fiscais antiga.
     */
    private static synchronized void garantirEstrutura(Connection c) throws Exception {
        if (estruturaConferida) return;
        System.out.println("[NFC-e] NfceRepository v15 - tabela nfce_notas, reaproveita numeros rejeitados");
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS nfce_notas ("
                    + " ID_NOTA INT AUTO_INCREMENT PRIMARY KEY, ID_PEDIDO INT NULL,"
                    + " MODELO CHAR(2) NOT NULL DEFAULT '65', SERIE INT NOT NULL DEFAULT 1, NUMERO INT NOT NULL,"
                    + " STATUS VARCHAR(20) NOT NULL DEFAULT 'PENDENTE', CHAVE CHAR(44) NULL, PROTOCOLO VARCHAR(20) NULL,"
                    + " CPF_CNPJ_DEST VARCHAR(14) NULL, MOTIVO VARCHAR(500) NULL, CAMINHO_PDF VARCHAR(300) NULL,"
                    + " DATA_EMISSAO DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE KEY uk_nfce_numeracao (MODELO, SERIE, NUMERO),"
                    + " INDEX idx_nfce_pedido (ID_PEDIDO), INDEX idx_nfce_status (STATUS))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS controle_numeracao ("
                    + " MODELO CHAR(2) NOT NULL, SERIE INT NOT NULL, ULTIMO_NUMERO INT NOT NULL,"
                    + " PRIMARY KEY (MODELO, SERIE))");
            boolean temIdPedido;
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pre_vendas' AND COLUMN_NAME = 'ID_PEDIDO'")) {
                rs.next();
                temIdPedido = rs.getInt(1) > 0;
            }
            boolean temTentativa;
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'nfce_notas' AND COLUMN_NAME = 'TENTATIVA'")) {
                rs.next();
                temTentativa = rs.getInt(1) > 0;
            }
            if (!temTentativa) {
                st.executeUpdate("ALTER TABLE nfce_notas ADD COLUMN TENTATIVA INT NOT NULL DEFAULT 1");
                System.out.println("[NFC-e] Coluna nfce_notas.TENTATIVA criada.");
            }
            boolean temQr;
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'nfce_notas' AND COLUMN_NAME = 'URL_QRCODE'")) {
                rs.next();
                temQr = rs.getInt(1) > 0;
            }
            if (!temQr) {
                st.executeUpdate("ALTER TABLE nfce_notas ADD COLUMN URL_QRCODE VARCHAR(700) NULL, "
                        + "ADD COLUMN FORMA_PAGAMENTO VARCHAR(30) NULL, ADD COLUMN VALOR_TOTAL DECIMAL(12,2) NULL");
                System.out.println("[NFC-e] Colunas URL_QRCODE, FORMA_PAGAMENTO, VALOR_TOTAL criadas.");
            }
            if (!temIdPedido) {
                st.executeUpdate("ALTER TABLE pre_vendas ADD COLUMN ID_PEDIDO INT NULL, ADD INDEX idx_prevenda_pedido (ID_PEDIDO)");
                System.out.println("[NFC-e] Coluna pre_vendas.ID_PEDIDO criada.");
            }
        }
        estruturaConferida = true;
    }

    /**
     * Reserva um numero para a NFC-e e marca a nota como PENDENTE.
     * Retorna {ID_NOTA, NUMERO, TENTATIVA}.
     *
     * 1) Reaproveita o MENOR numero REJEITADO (nunca autorizado), para nao deixar buracos.
     * 2) Se nao houver, pega o proximo da controle_numeracao (com trava, seguro para varios caixas).
     */
    public int[] reservarNumero(String cpfCnpjDest) throws Exception {
        return reservarNumero("65", ConfigFiscal.SERIE, cpfCnpjDest);
    }

    /**
     * 1.29.0: notas REJEITADA desta serie que ja tem chave enviada. Consulta cada chave na SEFAZ (fora da trava):
     * autorizada -> AUTORIZADA (com protocolo); cancelada -> CANCELADA; "nao consta" (217) -> pode reaproveitar.
     * Sem resposta / outra situacao -> devolvida no conjunto "nao reusar" (o numero espera o Agente de Sequencia).
     */
    private java.util.Set<Integer> conferirRejeitadasComChave(String modelo, int serie) {
        java.util.Set<Integer> naoReusar = new java.util.HashSet<>();
        List<int[]> ids = new ArrayList<>();
        List<String> chaves = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT ID_NOTA, NUMERO, CHAVE FROM nfce_notas WHERE MODELO=? AND SERIE=? "
                    + "AND STATUS='REJEITADA' AND CHAVE IS NOT NULL AND LENGTH(CHAVE) = 44 ORDER BY NUMERO LIMIT 20")) {
                ps.setString(1, modelo);
                ps.setInt(2, serie);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) { ids.add(new int[]{rs.getInt(1), rs.getInt(2)}); chaves.add(rs.getString(3).trim()); }
                }
            }
        } catch (Exception e) {
            System.out.println("[Numeracao] Nao conferiu as rejeitadas com chave: " + e.getMessage());
            return naoReusar;
        }
        if (ids.isEmpty()) return naoReusar;
        fiscal.sefaz.SefazNfeClient sefaz = new fiscal.sefaz.SefazNfeClient();
        for (int i = 0; i < ids.size(); i++) {
            int id = ids.get(i)[0], num = ids.get(i)[1];
            RetornoNfce r = sefaz.consultarProtocolo(chaves.get(i));
            String st = r.cStat == null ? "" : r.cStat.trim();
            String novo = null;
            if (!r.semResposta && ("100".equals(st) || "150".equals(st))) novo = "AUTORIZADA";
            else if (!r.semResposta && ("101".equals(st) || "151".equals(st) || "155".equals(st))) novo = "CANCELADA";
            else if (!r.semResposta && "217".equals(st)) continue;   // a SEFAZ nao tem esta chave: numero livre para reaproveitar
            if (novo == null) {
                naoReusar.add(id);
                System.out.println("[Numeracao] Numero " + num + " (modelo " + modelo + ") nao sera reaproveitado: situacao na SEFAZ nao confirmada ("
                        + st + " " + r.motivo + ")");
                continue;
            }
            naoReusar.add(id);
            try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                    "UPDATE nfce_notas SET STATUS=?, PROTOCOLO=COALESCE(NULLIF(?, ''), PROTOCOLO), MOTIVO=? WHERE ID_NOTA=? AND STATUS='REJEITADA'")) {
                ps.setString(1, novo);
                ps.setString(2, r.protocolo == null ? "" : r.protocolo);
                ps.setString(3, st + " - " + r.motivo + " (conferido na SEFAZ antes de reaproveitar o numero)");
                ps.setInt(4, id);
                ps.executeUpdate();
                System.out.println("[Numeracao] Numero " + num + " (modelo " + modelo + ") estava REJEITADA mas na SEFAZ esta " + novo + ": corrigido, nao sera reaproveitado.");
            } catch (Exception e) {
                System.out.println("[Numeracao] Nao gravou a situacao do numero " + num + ": " + e.getMessage());
            }
        }
        return naoReusar;
    }

    /** Reserva de numero para o modelo informado (65 = NFC-e, 55 = NF-e). */
    public int[] reservarNumero(String modelo, int serie, String cpfCnpjDest) throws Exception {
        // 1.29.0: numero "REJEITADA" que ja teve a chave enviada pode ter sido AUTORIZADO na SEFAZ (resposta perdida,
        // erro depois do envio). Antes de reaproveitar, confere a chave: autorizada -> volta a AUTORIZADA e nao e reusada.
        // Evita a duplicidade 539 que gravava o cliente/CNPJ de outra venda em cima da nota boa (ex.: NF-e 713 e 718).
        java.util.Set<Integer> naoReusar = conferirRejeitadasComChave(modelo, serie);
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                // trava a linha da serie primeiro (fila entre os caixas)
                int ultimo;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT ULTIMO_NUMERO FROM controle_numeracao WHERE MODELO=? AND SERIE=? FOR UPDATE")) {
                    ps.setString(1, modelo);
                    ps.setInt(2, serie);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new Exception("Numeracao do modelo " + modelo + " serie " + serie
                                + " nao cadastrada. Rode no MySQL (troque 0 pelo ULTIMO numero ja emitido): "
                                + "INSERT INTO controle_numeracao VALUES ('" + modelo + "', " + serie + ", 0);"
                                + "\n" + diagnosticoNumeracao(c));
                        ultimo = rs.getInt(1);
                    }
                }

                // 1) numero rejeitado ate o ULTIMO_NUMERO para reaproveitar
                int idRej = 0, numRej = 0, tentRej = 0;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT ID_NOTA, NUMERO, TENTATIVA FROM nfce_notas WHERE MODELO=? AND SERIE=? "
                                + "AND STATUS='REJEITADA' AND NUMERO<=? ORDER BY NUMERO FOR UPDATE")) {
                    ps.setString(1, modelo);
                    ps.setInt(2, serie);
                    ps.setInt(3, ultimo);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            if (naoReusar.contains(rs.getInt(1))) continue;
                            idRej = rs.getInt(1); numRej = rs.getInt(2); tentRej = rs.getInt(3);
                            break;
                        }
                    }
                }

                // 2) senao, o proximo da sequencia PULANDO os numeros ja gravados na nfce_notas
                boolean avancaSequencia = false;
                if (idRej == 0) {
                    int[] prox = proximoLivre(c, modelo, serie, ultimo, true, naoReusar);
                    if (prox[0] > ultimo + 1) {
                        System.out.println("[" + ("55".equals(modelo) ? "NF-e" : "NFC-e") + "] Numeros " + (ultimo + 1)
                                + (prox[0] - 1 > ultimo + 1 ? " a " + (prox[0] - 1) : "") + " ja usados - pulando para " + prox[0]);
                    }
                    if (prox[1] != 0) { idRej = prox[1]; numRej = prox[0]; tentRej = prox[2]; avancaSequencia = true; }
                    else {
                        int numero = prox[0];
                        try (PreparedStatement ps = c.prepareStatement(
                                "UPDATE controle_numeracao SET ULTIMO_NUMERO=? WHERE MODELO=? AND SERIE=?")) {
                            ps.setInt(1, numero);
                            ps.setString(2, modelo);
                            ps.setInt(3, serie);
                            ps.executeUpdate();
                        }
                        int idNota;
                        try (PreparedStatement ps = c.prepareStatement(
                                "INSERT INTO nfce_notas (MODELO, SERIE, NUMERO, STATUS, CPF_CNPJ_DEST) VALUES (?, ?, ?, 'PENDENTE', ?)",
                                Statement.RETURN_GENERATED_KEYS)) {
                            ps.setString(1, modelo);
                            ps.setInt(2, serie);
                            ps.setInt(3, numero);
                            ps.setString(4, cpfCnpjDest == null || cpfCnpjDest.isEmpty() ? null : cpfCnpjDest);
                            ps.executeUpdate();
                            try (ResultSet rs = ps.getGeneratedKeys()) {
                                rs.next();
                                idNota = rs.getInt(1);
                            }
                        }
                        c.commit();
                        return new int[]{idNota, numero, 1};
                    }
                }

                // numero rejeitado reaproveitado (ate o ULTIMO_NUMERO ou encontrado no caminho)
                if (avancaSequencia) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE controle_numeracao SET ULTIMO_NUMERO=? WHERE MODELO=? AND SERIE=? AND ULTIMO_NUMERO<?")) {
                        ps.setInt(1, numRej);
                        ps.setString(2, modelo);
                        ps.setInt(3, serie);
                        ps.setInt(4, numRej);
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE nfce_notas SET STATUS='PENDENTE', TENTATIVA=TENTATIVA+1, MOTIVO=NULL, "
                                + "CPF_CNPJ_DEST=?, DATA_EMISSAO=NOW() WHERE ID_NOTA=? AND STATUS='REJEITADA'")) {
                    ps.setString(1, cpfCnpjDest == null || cpfCnpjDest.isEmpty() ? null : cpfCnpjDest);
                    ps.setInt(2, idRej);
                    if (ps.executeUpdate() != 1) throw new Exception("O numero rejeitado " + numRej + " mudou de situacao. Tente de novo.");
                }
                c.commit();
                System.out.println("[" + ("55".equals(modelo) ? "NF-e" : "NFC-e") + "] Reaproveitando numero rejeitado " + numRej);
                return new int[]{idRej, numRej, tentRej + 1};
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Banco em que o sistema esta conectado e as linhas que ele enxerga na controle_numeracao. */
    private static String diagnosticoNumeracao(Connection c) {
        StringBuilder sb = new StringBuilder();
        try (Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT DATABASE()")) {
                if (rs.next()) sb.append("Banco usado pelo sistema: ").append(rs.getString(1)).append("\n");
            }
            sb.append("Linhas que o sistema enxerga na controle_numeracao:");
            try (ResultSet rs = st.executeQuery("SELECT MODELO, SERIE, ULTIMO_NUMERO FROM controle_numeracao")) {
                int n = 0;
                while (rs.next()) {
                    sb.append("\n  - modelo [").append(rs.getString(1)).append("] serie ").append(rs.getString(2))
                            .append(" ultimo ").append(rs.getString(3));
                    n++;
                }
                if (n == 0) sb.append(" (nenhuma)");
            }
            sb.append("\nSe voce ja cadastrou pelo MySQL, rode COMMIT; na janela do MySQL e confira se ela esta no mesmo banco.");
        } catch (Exception e) {
            sb.append("(nao foi possivel consultar: ").append(e.getMessage()).append(")");
        }
        return sb.toString();
    }

    /** Nova tentativa do mesmo numero (mesma tela): incrementa e devolve o numero da tentativa. */
    public int novaTentativa(int idNota) throws Exception {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE nfce_notas SET TENTATIVA = TENTATIVA + 1, STATUS='PENDENTE' WHERE ID_NOTA=?")) {
                ps.setInt(1, idNota);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT TENTATIVA FROM nfce_notas WHERE ID_NOTA=?")) {
                ps.setInt(1, idNota);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 1;
                }
            }
        }
    }

    /**
     * Registra a NFC-e autorizada tambem na tabela geral notas_fiscais (usada pelo resto do sistema
     * e, futuramente, pela NF-e). Nao grava duas vezes a mesma chave.
     */
    public void registrarEmNotasFiscais(int idPedido, int numero, int serie, String cliente, String chave,
                                        BigDecimal total) throws Exception {
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM notas_fiscais WHERE chave_acesso = ?")) {
                ps.setString(1, chave);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) return;
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO notas_fiscais (venda_id, tipo_doc, numero_nfce, serie, num_caixa, cliente_nome, "
                            + "chave_acesso, valor_total, status) VALUES (?, 'NFCE', ?, ?, ?, ?, ?, ?, 'AUTORIZADA')")) {
                ps.setInt(1, idPedido);
                ps.setString(2, String.valueOf(numero));
                ps.setString(3, String.valueOf(serie));
                ps.setInt(4, ConfigFiscal.NUM_CAIXA);
                ps.setString(5, cliente == null || cliente.trim().isEmpty() ? "CONSUMIDOR"
                        : (cliente.trim().length() > 100 ? cliente.trim().substring(0, 100) : cliente.trim()));
                ps.setString(6, chave);
                ps.setBigDecimal(7, total);
                ps.executeUpdate();
            }
        }
    }

    /** Guarda o QR Code e os dados usados na reimpressao. */
    public void gravarDadosCupom(int idNota, String urlQrCode, String formaPagamento, BigDecimal total) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE nfce_notas SET URL_QRCODE=?, FORMA_PAGAMENTO=?, VALOR_TOTAL=? WHERE ID_NOTA=?")) {
            ps.setString(1, urlQrCode);
            ps.setString(2, formaPagamento);
            ps.setBigDecimal(3, total);
            ps.setInt(4, idNota);
            ps.executeUpdate();
        }
    }

    /** Linha da lista de reimpressao. */
    public static class NotaResumo {
        public String modelo = "65";   // 65 = NFC-e, 55 = NF-e
        public int idNota, numero, serie, idPedido;
        public java.sql.Timestamp data;
        public String cpf, chave, caminhoPdf;
        public BigDecimal total;
    }

    /**
     * NFC-e autorizadas para reimpressao. 'filtro' pode ser numero da nota, numero do pedido
     * (lido pelo codigo de barras do cupom) ou a chave. Vazio = ultimas 100.
     */
    public java.util.List<NotaResumo> listarAutorizadas(String filtro) throws Exception {
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            String f = filtro == null ? "" : filtro.replaceAll("[^0-9]", "");
            String sql = "SELECT n.ID_NOTA, n.NUMERO, n.SERIE, n.DATA_EMISSAO, n.ID_PEDIDO, n.CPF_CNPJ_DEST, n.CHAVE, "
                    + "n.CAMINHO_PDF, COALESCE(n.VALOR_TOTAL, p.VALOR_TOTAL_PEDIDO) AS TOTAL "
                    + "FROM nfce_notas n LEFT JOIN pedidos_finalizados p ON p.ID_PEDIDO = n.ID_PEDIDO "
                    + "WHERE n.STATUS = 'AUTORIZADA' AND n.MODELO = '65' "
                    + (f.isEmpty() ? "" : "AND (n.NUMERO = ? OR n.ID_PEDIDO = ? OR n.CHAVE = ?) ")
                    + "ORDER BY n.NUMERO DESC LIMIT 100";
            java.util.List<NotaResumo> lista = new java.util.ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (!f.isEmpty()) {
                    long num = f.length() <= 9 ? Long.parseLong(f) : -1;
                    ps.setLong(1, num);
                    ps.setLong(2, num);
                    ps.setString(3, f);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        NotaResumo r = new NotaResumo();
                        r.idNota = rs.getInt("ID_NOTA");
                        r.numero = rs.getInt("NUMERO");
                        r.serie = rs.getInt("SERIE");
                        r.data = util.DataBanco.ler(rs, "DATA_EMISSAO");
                        r.idPedido = rs.getInt("ID_PEDIDO");
                        r.cpf = rs.getString("CPF_CNPJ_DEST");
                        r.chave = rs.getString("CHAVE");
                        r.caminhoPdf = rs.getString("CAMINHO_PDF");
                        r.total = rs.getBigDecimal("TOTAL");
                        lista.add(r);
                    }
                }
            }
            return lista;
        }
    }

    /** Monta o cupom (2a via) a partir do banco: nota + pedido + itens da pre_vendas ligados ao pedido. */
    public CupomNfce carregarCupom(int idNota) throws Exception {
        CupomNfce cp = new CupomNfce();
        cp.segundaVia = true;
        cp.ambiente = ConfigFiscal.AMBIENTE;
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT n.*, p.FORMA_PAGAMENTO AS FORMA_PED, p.VALOR_TOTAL_PEDIDO FROM nfce_notas n "
                            + "LEFT JOIN pedidos_finalizados p ON p.ID_PEDIDO = n.ID_PEDIDO WHERE n.ID_NOTA = ?")) {
                ps.setInt(1, idNota);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("Nota nao encontrada.");
                    cp.numero = rs.getInt("NUMERO");
                    cp.serie = rs.getInt("SERIE");
                    cp.chave = nv(rs.getString("CHAVE"));
                    cp.protocolo = nv(rs.getString("PROTOCOLO"));
                    java.sql.Timestamp t = util.DataBanco.ler(rs, "DATA_EMISSAO");
                    if (t != null) cp.dataEmissao = t.toLocalDateTime();
                    cp.cpfCnpj = nv(rs.getString("CPF_CNPJ_DEST"));
                    cp.idPedido = rs.getInt("ID_PEDIDO");
                    cp.urlQrCode = nv(rs.getString("URL_QRCODE"));
                    String forma = rs.getString("FORMA_PAGAMENTO");
                    cp.formaPagamento = forma != null ? forma : nv(rs.getString("FORMA_PED"));
                    BigDecimal tot = rs.getBigDecimal("VALOR_TOTAL");
                    if (tot == null) tot = rs.getBigDecimal("VALOR_TOTAL_PEDIDO");
                    cp.total = tot == null ? BigDecimal.ZERO : tot;
                }
            }
            if (cp.urlQrCode.isEmpty()) {
                cp.urlQrCode = QrCodeNfce.calcularV2(cp.chave, cp.ambiente, ConfigFiscal.CSC_ID, ConfigFiscal.CSC);
            }
            if (cp.idPedido > 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT pv.COD_PRODUTO, p.codigo_produto AS COD_CADASTRO, COALESCE(NULLIF(TRIM(pv.DESCRICAO),''), NULLIF(TRIM(pv.PRODUTO),''), p.descricao) AS DESCR, "
                                + "pv.UNIDADE AS UNID_PV, p.unidade AS UNID_PROD, pv.QUANTIDADE, pv.PRECO_UNITARIO, pv.VALOR_TOTAL "
                                + "FROM pre_vendas pv LEFT JOIN produtos p ON p.controle = pv.COD_PRODUTO "
                                + "WHERE pv.ID_PEDIDO = ? ORDER BY pv.ID_PRE_VENDA")) {
                    ps.setInt(1, cp.idPedido);
                    try (ResultSet rs = ps.executeQuery()) {
                        BigDecimal soma = BigDecimal.ZERO;
                        while (rs.next()) {
                            CupomNfce.Item it = new CupomNfce.Item();
                            String codCad = nv(rs.getString("COD_CADASTRO"));
                            it.codigo = !codCad.isEmpty() && !"0".equals(codCad) ? codCad : String.valueOf(rs.getLong("COD_PRODUTO"));
                            it.descricao = nv(rs.getString("DESCR"));
                            it.unidade = unidadeValida(rs.getString("UNID_PROD"), rs.getString("UNID_PV"));
                            it.quantidade = rs.getBigDecimal("QUANTIDADE");
                            it.valorUnitario = rs.getBigDecimal("PRECO_UNITARIO");
                            it.valorTotal = rs.getBigDecimal("VALOR_TOTAL");
                            soma = soma.add(it.valorTotal);
                            cp.itens.add(it);
                        }
                        if (cp.total.signum() == 0) cp.total = soma;
                    }
                }
            }
        }
        return cp;
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    /**
     * Procura uma NFC-e ja AUTORIZADA para a mesma venda: mesmo cliente, mesmo caixa (se informado),
     * mesmo total e exatamente os mesmos itens (produto, quantidade e valor), dentro da janela de minutos.
     * Protege contra emitir duas notas quando o PDV grava a mesma venda de novo.
     */
    public NotaResumo buscarNotaMesmaVenda(int codCliente, String ip, List<ItemNfce> itens, BigDecimal total,
                                           int janelaMinutos) throws Exception {
        java.util.List<String> assinaturaAtual = assinatura(itens);
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            String sql = "SELECT n.ID_NOTA, n.NUMERO, n.SERIE, n.DATA_EMISSAO, n.ID_PEDIDO, n.CPF_CNPJ_DEST, n.CHAVE, "
                    + "n.CAMINHO_PDF, p.VALOR_TOTAL_PEDIDO FROM nfce_notas n "
                    + "JOIN pedidos_finalizados p ON p.ID_PEDIDO = n.ID_PEDIDO "
                    + "WHERE n.STATUS = 'AUTORIZADA' AND n.MODELO = '65' AND p.COD_CLIENTE = ? AND ABS(p.VALOR_TOTAL_PEDIDO - ?) < 0.01 "
                    + "AND n.DATA_EMISSAO >= NOW() - INTERVAL ? MINUTE "
                    + (ip != null ? "AND TRIM(p.IP_TERMINAL) = ? " : "")
                    + "ORDER BY n.ID_NOTA DESC LIMIT 10";
            java.util.List<NotaResumo> candidatas = new java.util.ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, codCliente);
                ps.setBigDecimal(2, total);
                ps.setInt(3, janelaMinutos);
                if (ip != null) ps.setString(4, ip);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        NotaResumo r = new NotaResumo();
                        r.idNota = rs.getInt("ID_NOTA");
                        r.numero = rs.getInt("NUMERO");
                        r.serie = rs.getInt("SERIE");
                        r.data = util.DataBanco.ler(rs, "DATA_EMISSAO");
                        r.idPedido = rs.getInt("ID_PEDIDO");
                        r.cpf = rs.getString("CPF_CNPJ_DEST");
                        r.chave = rs.getString("CHAVE");
                        r.caminhoPdf = rs.getString("CAMINHO_PDF");
                        r.total = rs.getBigDecimal("VALOR_TOTAL_PEDIDO");
                        candidatas.add(r);
                    }
                }
            }
            for (NotaResumo r : candidatas) {
                java.util.List<String> daNota = new java.util.ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT COD_PRODUTO, QUANTIDADE, VALOR_TOTAL FROM pre_vendas WHERE ID_PEDIDO = ?")) {
                    ps.setInt(1, r.idPedido);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            daNota.add(rs.getLong(1) + "|" + rs.getBigDecimal(2).stripTrailingZeros().toPlainString()
                                    + "|" + rs.getBigDecimal(3).setScale(2, java.math.RoundingMode.HALF_UP));
                        }
                    }
                }
                java.util.Collections.sort(daNota);
                if (daNota.equals(assinaturaAtual)) return r;
            }
        }
        return null;
    }

    /** Mesma verificacao de "venda ja emitida", para NF-e registradas na notas_fiscais. */
    public NotaResumo buscarNfeMesmaVenda(int codCliente, String ip, List<ItemNfce> itens, BigDecimal total,
                                          int janelaMinutos) throws Exception {
        java.util.List<String> assinaturaAtual = assinatura(itens);
        try (Connection c = conexao()) {
            String sql = "SELECT nf.id, nf.numero_nfe, nf.serie, nf.data_emissao, nf.venda_id, nf.chave_acesso "
                    + "FROM notas_fiscais nf JOIN pedidos_finalizados p ON p.ID_PEDIDO = nf.venda_id "
                    + "WHERE nf.tipo_doc = 'NFE' AND nf.status = 'AUTORIZADA' AND p.COD_CLIENTE = ? "
                    + "AND ABS(p.VALOR_TOTAL_PEDIDO - ?) < 0.01 AND nf.data_emissao >= NOW() - INTERVAL ? MINUTE "
                    + (ip != null ? "AND TRIM(p.IP_TERMINAL) = ? " : "")
                    + "ORDER BY nf.id DESC LIMIT 10";
            java.util.List<NotaResumo> candidatas = new java.util.ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, codCliente);
                ps.setBigDecimal(2, total);
                ps.setInt(3, janelaMinutos);
                if (ip != null) ps.setString(4, ip);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        NotaResumo r = new NotaResumo();
                        r.modelo = "55";
                        r.idNota = rs.getInt(1);
                        try { r.numero = Integer.parseInt(nv(rs.getString(2)).replaceAll("[^0-9]", "")); } catch (Exception e) { r.numero = 0; }
                        try { r.serie = Integer.parseInt(nv(rs.getString(3)).replaceAll("[^0-9]", "")); } catch (Exception e) { r.serie = 1; }
                        r.data = util.DataBanco.ler(rs, 4);
                        r.idPedido = rs.getInt(5);
                        r.chave = rs.getString(6);
                        r.total = total;
                        candidatas.add(r);
                    }
                }
            }
            for (NotaResumo r : candidatas) {
                java.util.List<String> daNota = new java.util.ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT COD_PRODUTO, QUANTIDADE, VALOR_TOTAL FROM pre_vendas WHERE ID_PEDIDO = ?")) {
                    ps.setInt(1, r.idPedido);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            daNota.add(rs.getLong(1) + "|" + rs.getBigDecimal(2).stripTrailingZeros().toPlainString()
                                    + "|" + rs.getBigDecimal(3).setScale(2, java.math.RoundingMode.HALF_UP));
                        }
                    }
                }
                java.util.Collections.sort(daNota);
                if (daNota.equals(assinaturaAtual)) return r;
            }
        }
        return null;
    }

    /**
     * Destinatario da NF-e a partir da tabela cadastro (le as colunas pelo nome, aceitando variacoes).
     * Se o endereco nao tiver coluna de numero, separa o numero do fim do endereco ("RUA X 357").
     */
    public DestinatarioNfe carregarDestinatario(int idCliente) throws Exception {
        DestinatarioNfe d = new DestinatarioNfe();
        d.id = idCliente;
        try (Connection cx = conexao()) {
            CodigoMunicipio.garantirColuna(cx);
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM cadastro WHERE id = ? LIMIT 1")) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new Exception("Cliente " + idCliente + " nao encontrado na tabela cadastro.");
                java.util.Map<String, String> col = new java.util.HashMap<>();
                java.sql.ResultSetMetaData md = rs.getMetaData();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    Object v = rs.getObject(i);
                    col.put(md.getColumnLabel(i).toLowerCase(), v == null ? "" : String.valueOf(v).trim());
                }
                d.nome = primeiraColuna(col, "nome", "razao_social", "nome_razao", "razao");
                d.cpfCnpj = primeiraColuna(col, "cpf_cnpj", "cnpj", "cpf").replaceAll("[^0-9]", "");
                d.ie = primeiraColuna(col, "ie", "inscricao_estadual", "rg_ie");
                d.logradouro = primeiraColuna(col, "endereco", "logradouro", "rua");
                d.numero = primeiraColuna(col, "numero", "nro", "num", "numero_endereco");
                d.complemento = primeiraColuna(col, "complemento");
                d.bairro = primeiraColuna(col, "bairro");
                d.municipio = primeiraColuna(col, "cidade", "municipio");
                d.codigoMunicipio = primeiraColuna(col, "cod_municipio", "codigo_municipio", "ibge", "cod_ibge", "codigo_ibge")
                        .replaceAll("[^0-9]", "");
                d.uf = primeiraColuna(col, "estado", "uf");
                d.cep = primeiraColuna(col, "cep").replaceAll("[^0-9]", "");
                d.email = primeiraColuna(col, "email", "e_mail");
                d.telefone = primeiraColuna(col, "telefone", "fone", "celular");
            }
        }
        separarNumero(d);
        // Sem o codigo IBGE no cadastro: procura (CEP / nome da cidade) e grava no cliente para as proximas notas
        if (!CodigoMunicipio.valido(d.codigoMunicipio) && (!d.municipio.isEmpty() || d.cep.length() == 8)) {
            String cod = CodigoMunicipio.resolver(d.cep, d.municipio, d.uf);
            if (CodigoMunicipio.valido(cod)) {
                d.codigoMunicipio = cod;
                try (Connection c = conexao()) {
                    CodigoMunicipio.gravar(c, idCliente, cod);
                } catch (Exception e) {
                    System.err.println("[IBGE] Codigo " + cod + " achado, mas nao gravado no cliente " + idCliente + ": " + e.getMessage());
                }
            }
        }
        return d;
    }

    /** "RUA ENG AUGUSTO FIGUEIREDO 357" -> logradouro "RUA ENG AUGUSTO FIGUEIREDO", numero "357". */
    static void separarNumero(DestinatarioNfe d) {
        if (d.numero.isEmpty()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("^(.*?)[,\\s]+(?:N[ºO°.]*\\s*)?(\\d+[A-Z]?)\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(d.logradouro);
            if (m.find() && !m.group(1).trim().isEmpty()) {
                d.logradouro = m.group(1).trim().replaceAll(",$", "");
                d.numero = m.group(2);
            }
        }
    }

    private static String primeiraColuna(java.util.Map<String, String> col, String... nomes) {
        for (String n : nomes) {
            String v = col.get(n);
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    /**
     * NF-e autorizada: numa unica transacao grava o pedido (TIPO_DOCUMENTO NFE), liga os itens
     * e registra a nota na notas_fiscais. Retorna o ID_PEDIDO.
     */
    public int confirmarAutorizacaoNfe(int idNota, RetornoNfce r, int numeroNfe, List<ItemNfce> itens, String ipTerminal,
                                       int codCliente, String nomeCliente, BigDecimal total,
                                       String formaPagamento, String caminhoPdf) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int idPedido;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO pedidos_finalizados (DATA_HORA_FINALIZACAO, IP_TERMINAL, COD_CLIENTE, "
                                + "VALOR_TOTAL_PEDIDO, FORMA_PAGAMENTO, TIPO_DOCUMENTO) VALUES (NOW(), ?, ?, ?, ?, 'NFE')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, ipTerminal == null ? "" : ipTerminal);
                    ps.setInt(2, codCliente);
                    ps.setBigDecimal(3, total);
                    ps.setString(4, formaPagamento);
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); idPedido = rs.getInt(1); }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE pre_vendas SET ID_PEDIDO=?, STATUS='PEDIDO_FINALIZADO' WHERE ID_PRE_VENDA=?")) {
                    for (ItemNfce it : itens) {
                        ps.setInt(1, idPedido);
                        ps.setInt(2, it.idPreVenda);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO notas_fiscais (venda_id, tipo_doc, numero_nfe, serie, num_caixa, cliente_nome, "
                                + "chave_acesso, valor_total, status) VALUES (?, 'NFE', ?, ?, ?, ?, ?, ?, 'AUTORIZADA')")) {
                    ps.setInt(1, idPedido);
                    ps.setString(2, String.valueOf(numeroNfe));
                    ps.setString(3, String.valueOf(ConfigFiscal.SERIE_NFE));
                    ps.setInt(4, ConfigFiscal.NUM_CAIXA);
                    ps.setString(5, nomeCliente == null ? "" : (nomeCliente.length() > 100 ? nomeCliente.substring(0, 100) : nomeCliente));
                    ps.setString(6, r.chave);
                    ps.setBigDecimal(7, total);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE nfce_notas SET ID_PEDIDO=?, STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, MOTIVO=?, "
                                + "CAMINHO_PDF=?, VALOR_TOTAL=?, FORMA_PAGAMENTO=? WHERE ID_NOTA=?")) {
                    ps.setInt(1, idPedido);
                    ps.setString(2, r.chave);
                    ps.setString(3, r.protocolo);
                    ps.setString(4, corta(r.motivo, 500));
                    ps.setString(5, caminhoPdf);
                    ps.setBigDecimal(6, total);
                    ps.setString(7, formaPagamento);
                    ps.setInt(8, idNota);
                    ps.executeUpdate();
                }
                c.commit();
                return idPedido;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static java.util.List<String> assinatura(List<ItemNfce> itens) {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (ItemNfce it : itens) {
            l.add(it.codProduto + "|" + it.quantidade.stripTrailingZeros().toPlainString()
                    + "|" + it.valorTotal.setScale(2, java.math.RoundingMode.HALF_UP));
        }
        java.util.Collections.sort(l);
        return l;
    }

    /** Atualiza a situacao da nota (rejeitada, sem resposta, descartada etc.). */
    public void atualizarSituacao(int idNota, String status, String motivo, String cpfCnpjDest) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE nfce_notas SET STATUS=?, MOTIVO=?, CPF_CNPJ_DEST=? WHERE ID_NOTA=?")) {
            ps.setString(1, status);
            ps.setString(2, corta(motivo, 500));
            ps.setString(3, cpfCnpjDest == null || cpfCnpjDest.isEmpty() ? null : cpfCnpjDest);
            ps.setInt(4, idNota);
            ps.executeUpdate();
        }
    }

    /**
     * Nota autorizada: numa unica transacao grava o pedido finalizado, liga os itens
     * ao pedido (pelo ID_PRE_VENDA de cada item, sem risco de pegar itens de outra venda)
     * e grava chave/protocolo na nota. Retorna o ID_PEDIDO gerado.
     */
    public int confirmarAutorizacao(int idNota, RetornoNfce r, List<ItemNfce> itens, String ipTerminal,
                                    int codCliente, BigDecimal total, String formaPagamento,
                                    String pastaPdf) throws Exception {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                int idPedido;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO pedidos_finalizados (DATA_HORA_FINALIZACAO, IP_TERMINAL, COD_CLIENTE, "
                                + "VALOR_TOTAL_PEDIDO, FORMA_PAGAMENTO, TIPO_DOCUMENTO) VALUES (NOW(), ?, ?, ?, ?, 'NFCE')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, ipTerminal == null ? "" : ipTerminal);
                    ps.setInt(2, codCliente);
                    ps.setBigDecimal(3, total);
                    ps.setString(4, formaPagamento);
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        rs.next();
                        idPedido = rs.getInt(1);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE pre_vendas SET ID_PEDIDO=?, STATUS='PEDIDO_FINALIZADO' WHERE ID_PRE_VENDA=?")) {
                    for (ItemNfce it : itens) {
                        ps.setInt(1, idPedido);
                        ps.setInt(2, it.idPreVenda);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE nfce_notas SET ID_PEDIDO=?, STATUS='AUTORIZADA', CHAVE=?, PROTOCOLO=?, "
                                + "MOTIVO=?, CAMINHO_PDF=? WHERE ID_NOTA=?")) {
                    ps.setInt(1, idPedido);
                    ps.setString(2, r.chave);
                    ps.setString(3, r.protocolo);
                    ps.setString(4, corta(r.motivo, 500));
                    ps.setString(5, pastaPdf);
                    ps.setInt(6, idNota);
                    ps.executeUpdate();
                }
                c.commit();
                return idPedido;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
