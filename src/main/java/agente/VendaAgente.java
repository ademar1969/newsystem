package agente;

import fiscal.ConfigFiscal;
import fiscal.EmissorNfceService;
import fiscal.EmissorNfeService;
import fiscal.ItemNfce;
import fiscal.NfceRepository;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Vendas feitas pelo celular.
 *
 * Fluxo:
 *  1. criar(): grava os itens em pre_vendas (STATUS PENDENTE, IP_TERMINAL "APP-n") e baixa o estoque,
 *     igual ao PDV. A venda aparece no Monitor de Pre-Vendas do sistema.
 *  2. validar(): confere cliente (endereco, IBGE...), produtos (NCM), certificado.
 *  3. solicitarNota(): coloca na fila do agente emissor, que usa o MESMO servico de NF-e do caixa
 *     (EmissorNfeService: numeracao com trava, reenvio com o mesmo numero, DANFE, pedido finalizado).
 *  4. enviarEmail(): DANFE + XML para o e-mail da ficha do cliente.
 *
 * O controle de cada venda do app fica na tabela app_venda.
 */
public final class VendaAgente {

    public static final String PRE_VENDA = "PRE_VENDA";
    public static final String NA_FILA = "NA_FILA";
    public static final String EMITINDO = "EMITINDO";
    public static final String AUTORIZADA = "AUTORIZADA";
    public static final String ERRO = "ERRO";
    public static final String CANCELADA = "CANCELADA";
    public static final String FINALIZADA_CAIXA = "FINALIZADA_CAIXA";
    /** 1.24.2: NF-e emitida pelo app e depois cancelada na SEFAZ (pelo sistema / tela de cancelamento). */
    public static final String NFE_CANCELADA = "NFE_CANCELADA";

    /**
     * Mesmos nomes usados pelo caixa (NfceNotaBuilder.codigoPagamento).
     * 1.11.0: so pagamento A VISTA pelo celular (crediario pede limite e comprovante no caixa).
     */
    public static final List<String> FORMAS = Arrays.asList("DINHEIRO", "PIX", "CARTAO DEBITO", "CARTAO CREDITO", "CREDIARIO");
    /** 1.23.0: crediario pelo celular (igual ao PDV: vai para a ficha do cliente depois da nota autorizada). */
    public static final String CREDIARIO = "CREDIARIO";

    /**
     * 1.11.0: naturezas de operacao que o celular pode escolher (mesma lista do Faturamento).
     * {CFOP dentro do estado, CFOP fora do estado, natureza (vai no XML), texto para o vendedor}
     */
    static final String[][] NATUREZAS = {
            {"5102", "6102", "VENDA DE MERCADORIA", "Venda de mercadoria de terceiros"},
            {"5405", "6404", "VENDA DE MERCADORIA", "Venda com ICMS por substituicao tributaria"},
            {"5101", "6101", "VENDA DE PRODUCAO", "Venda de producao do estabelecimento"},
            {"5949", "6949", "OUTRAS SAIDAS", "Outra saida nao especificada"},
    };

    /** Lista para o celular: codigo (CFOP interno), natureza e descricao. */
    public static List<Map<String, Object>> naturezas() {
        List<Map<String, Object>> l = new ArrayList<>();
        // 1.27.0: a natureza padrao da loja (CFOP_PADRAO do agente, ex.: 5405) vem em primeiro na lista
        String padrao = "";
        try { padrao = AgenteVendas.config().cfopPadrao; } catch (Throwable ignored) { }
        String[] primeiro = natureza(padrao);
        if (primeiro != null) l.add(Json.obj("codigo", primeiro[0], "cfopFora", primeiro[1], "natureza", primeiro[2], "descricao", primeiro[0] + "/" + primeiro[1] + " - " + primeiro[3]));
        for (String[] n : NATUREZAS) {
            if (n == primeiro) continue;
            l.add(Json.obj("codigo", n[0], "cfopFora", n[1], "natureza", n[2], "descricao", n[0] + "/" + n[1] + " - " + n[3]));
        }
        return l;
    }

    static String[] natureza(String cfop) {
        String c = cfop == null ? "" : cfop.replaceAll("\\D", "");
        for (String[] n : NATUREZAS) if (n[0].equals(c) || n[1].equals(c)) return n;
        return null;
    }

    /** CFOP certo pelo estado do cliente (5xxx dentro do estado, 6xxx fora). */
    static String cfopPeloEstado(String[] nat, String ufCliente) {
        try { ConfigFiscal.carregar(); } catch (Throwable ignored) { }
        String uf = ufCliente == null ? "" : ufCliente.trim();
        boolean fora = !uf.isEmpty() && ConfigFiscal.UF != null && !uf.equalsIgnoreCase(ConfigFiscal.UF.trim());
        return fora ? nat[1] : nat[0];
    }

    static boolean emailValido(String e) {
        return e != null && e.trim().matches("[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+");
    }

    /** Agente emissor: UMA nota por vez (a numeracao e sequencial). */
    private static final ExecutorService EMISSOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "agente-emissor-nfe");
        t.setDaemon(true);
        return t;
    });
    /** Emissor por venda: se a SEFAZ rejeitar, o reenvio usa o mesmo numero. */
    private static final Map<Integer, EmissorNfeService> EMISSORES = new ConcurrentHashMap<>();

    private static volatile boolean estruturaOk;

    private VendaAgente() { }

    private static Connection conexao() throws SQLException { return ClienteAgente.conexao(); }

    static void garantirEstrutura() throws SQLException {
        if (estruturaOk) return;
        try (Connection c = conexao(); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS app_venda ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY,"
                    + " TERMINAL VARCHAR(45) NOT NULL,"
                    + " COD_CLIENTE INT NOT NULL,"
                    + " NOME_CLIENTE VARCHAR(120),"
                    + " OPERADOR VARCHAR(50),"
                    + " FORMA_PAGAMENTO VARCHAR(30),"
                    + " VALOR_TOTAL DECIMAL(12,2) NOT NULL DEFAULT 0,"
                    + " STATUS VARCHAR(20) NOT NULL,"
                    + " ENVIAR_EMAIL TINYINT NOT NULL DEFAULT 0,"
                    + " EMAIL_ENVIADO VARCHAR(150),"
                    + " NUMERO_NFE INT,"
                    + " CHAVE VARCHAR(44),"
                    + " PROTOCOLO VARCHAR(30),"
                    + " ID_PEDIDO INT,"
                    + " CAMINHO_PDF VARCHAR(400),"
                    + " MENSAGEM TEXT,"
                    + " OBSERVACAO VARCHAR(255),"
                    + " CRIADO DATETIME NOT NULL,"
                    + " ATUALIZADO DATETIME NOT NULL,"
                    + " KEY idx_appvenda_terminal (TERMINAL),"
                    + " KEY idx_appvenda_operador (OPERADOR)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            // 1.11.0: natureza / CFOP escolhidos no celular e e-mail informado para a nota
            colunaSeFaltar(c, st, "CFOP", "VARCHAR(4) NULL");
            colunaSeFaltar(c, st, "NATUREZA", "VARCHAR(60) NULL");
            colunaSeFaltar(c, st, "EMAIL_DESTINO", "VARCHAR(150) NULL");
            // 1.30.0: vencimento do crediario (aaaa-mm-dd); vazio = vence no dia da emissao
            colunaSeFaltar(c, st, "VENCIMENTO", "VARCHAR(10) NULL");
            // 1.31.1: datas de entrega e de retirada da Ordem de Entrega (aaaa-mm-dd)
            colunaSeFaltar(c, st, "DATA_ENTREGA", "VARCHAR(10) NULL");
            colunaSeFaltar(c, st, "DATA_RETIRADA", "VARCHAR(10) NULL");
            // 1.23.0: venda gravada no sistema (vendas / itens_venda) depois da nota - equipamentos, Pedido A4, Painel
            colunaSeFaltar(c, st, "ID_VENDA", "INT NULL");
            // 1.23.0: imprimir na loja assim que a nota for autorizada (0 = nao) e junto a Ordem de Entrega
            colunaSeFaltar(c, st, "IMPRIMIR_VIAS", "INT NOT NULL DEFAULT 0");
            colunaSeFaltar(c, st, "IMPRIMIR_ORDEM", "TINYINT NOT NULL DEFAULT 0");
            // 1.23.0: texto do item na nota (ex.: codigo do produto no cliente) e o ultimo usado por cliente/produto
            st.executeUpdate("CREATE TABLE IF NOT EXISTS app_venda_item ("
                    + " ID_PRE_VENDA INT NOT NULL PRIMARY KEY,"
                    + " APP_VENDA INT NOT NULL,"
                    + " TEXTO VARCHAR(120) NOT NULL,"
                    + " KEY idx_appitem_venda (APP_VENDA)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS app_codigo_cliente_produto ("
                    + " COD_CLIENTE INT NOT NULL,"
                    + " CONTROLE INT NOT NULL,"
                    + " TEXTO VARCHAR(120) NOT NULL,"
                    + " ATUALIZADO DATETIME NOT NULL,"
                    + " PRIMARY KEY (COD_CLIENTE, CONTROLE)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            // Agente fechado no meio de uma emissao: nao reenvia sozinho
            st.executeUpdate("UPDATE app_venda SET STATUS='" + ERRO + "', ATUALIZADO=NOW(), MENSAGEM="
                    + "'A emissao foi interrompida (agente fechado). Confira em Pedidos / Notas do sistema antes de solicitar de novo.'"
                    + " WHERE STATUS IN ('" + NA_FILA + "','" + EMITINDO + "')");
        }
        estruturaOk = true;
    }

    private static void colunaSeFaltar(Connection c, Statement st, String coluna, String tipo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_venda' AND COLUMN_NAME = ?")) {
            ps.setString(1, coluna);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) return;
            }
        }
        st.executeUpdate("ALTER TABLE app_venda ADD COLUMN " + coluna + " " + tipo);
    }

    // ==================================================================
    // PRODUTOS
    // ==================================================================

    public static List<Map<String, Object>> produtos(String termo) throws Exception {
        return produtos(termo, 0);
    }

    /**
     * @param clienteId cliente escolhido no celular (0 = nenhum): traz o codigo do cliente usado da ultima vez
     *                  e quantas unidades do equipamento ja estao com ele.
     */
    public static List<Map<String, Object>> produtos(String termo, int clienteId) throws Exception {
        List<Map<String, Object>> l = produtosCadastro(termo);
        try {
            completarEquipamentos(l, clienteId);
        } catch (Exception e) {
            AgenteVendas.log("Equipamentos na lista de produtos: " + ClienteAgente.msg(e));
        }
        if (clienteId > 0 && !l.isEmpty()) {
            try {
                Map<Integer, String> cods = codigosDoCliente(clienteId);
                for (Map<String, Object> p : l) {
                    String cod = cods.get((Integer) p.get("controle"));
                    if (cod != null) p.put("codigoCliente", cod);
                }
            } catch (Exception e) {
                AgenteVendas.log("Codigo do cliente na lista de produtos: " + ClienteAgente.msg(e));
            }
        }
        return l;
    }

    /** Ultimo texto informado por produto para este cliente (controle -> texto). */
    static Map<Integer, String> codigosDoCliente(int clienteId) throws Exception {
        garantirEstrutura();
        Map<Integer, String> m = new java.util.HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT CONTROLE, TEXTO FROM app_codigo_cliente_produto WHERE COD_CLIENTE = ?")) {
            ps.setInt(1, clienteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put(rs.getInt(1), nvl(rs.getString(2)));
            }
        }
        return m;
    }

    /**
     * 1.23.0: produto com controle de unidades (chopeira...): quantas estao livres, quantas estao em cliente
     * (com o nome do cliente) e quantas ja estao com o cliente da venda.
     */
    private static void completarEquipamentos(List<Map<String, Object>> l, int clienteId) throws Exception {
        if (l.isEmpty()) return;
        StringBuilder in = new StringBuilder();
        for (Map<String, Object> p : l) in.append(in.length() == 0 ? "" : ",").append((Integer) p.get("controle"));
        try (Connection c = conexao()) {
            java.util.Set<Integer> controlados = new java.util.HashSet<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT controle FROM produto_complemento WHERE controla_unidades = 1 AND controle IN (" + in + ")")) {
                while (rs.next()) controlados.add(rs.getInt(1));
            } catch (SQLException semTabela) {
                return;   // sistema sem Controle de Equipamentos
            }
            if (controlados.isEmpty()) return;
            StringBuilder inc = new StringBuilder();
            for (int ctrl : controlados) inc.append(inc.length() == 0 ? "" : ",").append(ctrl);
            Map<Integer, int[]> cont = new java.util.HashMap<>();              // livres, em cliente, com este cliente
            Map<Integer, List<String>> emCliente = new java.util.HashMap<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT controle, identificacao, status, cliente_id, cliente_nome FROM equipamento_unidade "
                            + "WHERE controle IN (" + inc + ") AND status IN ('" + estoque.EquipamentoRepository.DISPONIVEL + "','"
                            + estoque.EquipamentoRepository.EM_CLIENTE + "') ORDER BY controle, identificacao")) {
                while (rs.next()) {
                    int ctrl = rs.getInt(1);
                    int[] n = cont.computeIfAbsent(ctrl, k -> new int[3]);
                    if (estoque.EquipamentoRepository.DISPONIVEL.equals(rs.getString(3))) {
                        n[0]++;
                    } else {
                        n[1]++;
                        boolean desteCliente = clienteId > 0 && String.valueOf(clienteId).equals(nvl(rs.getString(4)).trim());
                        if (desteCliente) n[2]++;
                        emCliente.computeIfAbsent(ctrl, k -> new ArrayList<>()).add(nvl(rs.getString(2)).trim() + " - "
                                + (nvl(rs.getString(5)).trim().isEmpty() ? "cliente " + nvl(rs.getString(4)) : rs.getString(5).trim())
                                + (desteCliente ? " (ESTE CLIENTE)" : ""));
                    }
                }
            }
            for (Map<String, Object> p : l) {
                int ctrl = (Integer) p.get("controle");
                if (!controlados.contains(ctrl)) continue;
                int[] n = cont.getOrDefault(ctrl, new int[3]);
                p.put("equipamento", Json.obj("disponiveis", n[0], "emCliente", n[1], "comEsteCliente", n[2],
                        "unidadesEmCliente", emCliente.getOrDefault(ctrl, new ArrayList<>())));
            }
        }
    }

    /**
     * 1.27.2: codigo de loja usado para filtrar produtos (LOJA da configuracao fiscal). Se NENHUM produto do
     * cadastro usa esse codigo (ex.: LOJA=000956 e os produtos estao com loja 1), o filtro e ignorado,
     * igual ao PDV - senao o app esconde o cadastro inteiro.
     */
    private static volatile String lojaCache = null;
    private static volatile long lojaCacheEm = 0;
    static String lojaQueFiltra() {
        String cfg = ConfigFiscal.LOJA == null ? "" : ConfigFiscal.LOJA.trim();
        if (cfg.isEmpty()) return "";
        if (lojaCache != null && cfg.equals(lojaCacheCfg) && System.currentTimeMillis() - lojaCacheEm < 300_000) return lojaCache;
        String r = cfg;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT 1 FROM produtos WHERE loja = ? LIMIT 1")) {
            ps.setLong(1, Long.parseLong(cfg));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    r = "";
                    if (!cfg.equals(lojaCacheCfg)) AgenteVendas.log("LOJA=" + cfg + " da configuracao fiscal nao aparece em nenhum produto: o app mostra todos os produtos (como o PDV).");
                }
            }
        } catch (NumberFormatException e) {
            r = "";
        } catch (Exception e) {
            return cfg;
        }
        lojaCacheCfg = cfg;
        lojaCache = r;
        lojaCacheEm = System.currentTimeMillis();
        return r;
    }
    private static volatile String lojaCacheCfg = "";

    /** Produto vale para esta loja: loja vazia / 0 / igual a do config (compara como numero: '01' = 1). */
    private static boolean mesmaLoja(String lojaProd, String lojaConfig) {
        if (lojaProd == null || lojaProd.trim().isEmpty() || lojaProd.trim().equals("0")) return true;
        try { return Long.parseLong(lojaProd.trim()) == Long.parseLong(lojaConfig.trim()); } catch (Exception e) { return lojaProd.trim().equalsIgnoreCase(lojaConfig.trim()); }
    }

    private static List<Map<String, Object>> produtosCadastro(String termo) throws Exception {
        carregarFiscalSemErro();
        String t = termo == null ? "" : termo.trim();
        String lojaF = lojaQueFiltra();   // 1.27.2: so filtra se algum produto usa o codigo de loja da configuracao
        boolean loja = !lojaF.isEmpty();
        long num = -1;
        try { num = Long.parseLong(t); } catch (Exception ignored) { }
        List<Map<String, Object>> l = new ArrayList<>();
        List<Map<String, Object>> ocultos = new ArrayList<>();
        // 1.27.0: cada palavra em qualquer ordem ("CHOPP IPA" acha "CHOPP KREMER IPA"); inativo e de outra loja
        // voltam marcados (vermelho riscado no app, sem poder incluir), para o vendedor saber por que nao aparece
        String[] palavras = t.isEmpty() ? new String[0] : t.split("\\s+");
        StringBuilder like = new StringBuilder();
        for (int k = 0; k < palavras.length; k++) like.append(k == 0 ? "" : " AND ").append("descricao LIKE ?");
        try (Connection c = conexao()) {
            util.ProdutoAtivo.garantir(c);
            try (PreparedStatement ps = c.prepareStatement(
                "SELECT controle, codigo_produto, ean, descricao, preco, unidade, ncm, loja, "
                + util.ProdutoAtivo.coluna(c, "") + " AS ativo, "
                + " COALESCE(saldo_estoque, estoque, 0) AS saldo FROM produtos WHERE "
                + (t.isEmpty() ? "1=1" : "((" + like + ") OR ean = ? OR codigo_produto = ? OR controle = ?)")
                + " ORDER BY descricao LIMIT 120")) {
            int i = 1;
            if (!t.isEmpty()) {
                for (String p : palavras) ps.setString(i++, "%" + p + "%");
                ps.setString(i++, t);
                ps.setLong(i++, num);
                ps.setLong(i++, num);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String ncm = ClienteAgente.dig(rs.getString("ncm"));
                    String lojaProd = nvl(rs.getString("loja")).trim();
                    // 1.31.1: so o INATIVO fica bloqueado. Produto com outro codigo de loja entra normalmente (igual ao PDV,
                    // que vende esses produtos); a nota acha o cadastro dele mesmo fora do codigo da loja.
                    String oculto = !util.ProdutoAtivo.ativo(rs) ? "INATIVO" : "";
                    Map<String, Object> p = Json.obj("controle", rs.getInt("controle"),
                            "codigo", rs.getString("codigo_produto") == null ? "" : rs.getString("codigo_produto"),
                            "ean", nvl(rs.getString("ean")),
                            "descricao", nvl(rs.getString("descricao")),
                            "preco", rs.getBigDecimal("preco") == null ? BigDecimal.ZERO : rs.getBigDecimal("preco"),
                            "unidade", nvl(rs.getString("unidade")).isEmpty() ? "UN" : rs.getString("unidade").trim(),
                            "ncm", ncm,
                            "ncmOk", EmissorNfceService.ncmValido(ncm),
                            "estoque", rs.getBigDecimal("saldo"));
                    if (oculto.isEmpty()) { if (l.size() < 40) l.add(p); }
                    else if (ocultos.size() < 20) { p.put("oculto", oculto); ocultos.add(p); }
                }
            }
            }
        }
        l.addAll(ocultos);
        return l;
    }

    // ==================================================================
    // CRIAR VENDA (pre-venda)
    // ==================================================================

    public static Map<String, Object> criar(Map<String, Object> dados, String usuario) throws Exception {
        garantirEstrutura();
        carregarFiscalSemErro();
        int idCliente = Json.inteiro(dados, "clienteId", 0);
        Map<String, Object> cli = idCliente > 0 ? ClienteAgente.cliente(idCliente) : null;
        if (cli == null) throw new IllegalArgumentException("Escolha o cliente da venda.");
        if ("Inativo".equals(cli.get("status"))) throw new IllegalArgumentException("Cliente INATIVO: nao e possivel vender.");
        String forma = Json.str(dados, "formaPagamento").toUpperCase();
        if (!FORMAS.contains(forma)) throw new IllegalArgumentException("Forma de pagamento invalida. Use: " + String.join(", ", FORMAS) + ".");
        if (CREDIARIO.equals(forma) && idCliente <= 1)
            throw new IllegalArgumentException("Crediario so para cliente identificado (nao para consumidor final).");
        String codNat = Json.str(dados, "natureza");
        String[] nat = natureza(codNat.isEmpty() ? AgenteVendas.config().cfopPadrao : codNat);
        if (nat == null) nat = NATUREZAS[0];
        String cfopVenda = cfopPeloEstado(nat, String.valueOf(cli.get("uf")));
        List<Object> itensJson = Json.lista(dados, "itens");
        if (itensJson.isEmpty()) throw new IllegalArgumentException("Inclua pelo menos um produto.");
        String obs = corta(Json.str(dados, "observacao"), 200);
        // 1.30.0: vencimento do crediario (vazio = dia da emissao)
        java.time.LocalDate vencCred = null;
        if (CREDIARIO.equals(forma) && !Json.str(dados, "vencimento").trim().isEmpty()) {
            vencCred = dataIso(Json.str(dados, "vencimento"));
            if (vencCred == null) throw new IllegalArgumentException("Vencimento invalido.");
            if (vencCred.isBefore(java.time.LocalDate.now())) throw new IllegalArgumentException("O vencimento nao pode ser antes de hoje.");
            if (vencCred.equals(java.time.LocalDate.now())) vencCred = null;
        }
        String operador = corta("APP:" + usuario, 50);
        // 1.31.1: sem filtro de loja (igual ao PDV): produto com outro codigo de loja tambem entra na venda
        String lojaF = "";
        boolean loja = false;

        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                // preco do cadastro; o celular pode mandar outro valor ("preco") editado pelo vendedor
                List<Object[]> itens = new ArrayList<>();   // controle, descricao, unidade, qtd, unit, total
                List<String> alterados = new ArrayList<>();
                BigDecimal total = BigDecimal.ZERO;
                try (PreparedStatement ps = c.prepareStatement("SELECT controle, descricao, unidade, preco FROM produtos WHERE controle = ?"
                        + (loja ? " AND (loja = ? OR loja IS NULL OR loja = 0)" : "") + util.ProdutoAtivo.filtro(c, ""))) {   // 1.27.0: inativo nao entra
                    for (Object o : itensJson) {
                        @SuppressWarnings("unchecked") Map<String, Object> it = (Map<String, Object>) o;
                        int controle = Json.inteiro(it, "controle", 0);
                        BigDecimal qtd = Json.num(it, "quantidade");
                        if (qtd == null || qtd.signum() <= 0) throw new IllegalArgumentException("Quantidade invalida no produto " + controle);
                        ps.setInt(1, controle);
                        if (loja) ps.setInt(2, Integer.parseInt(lojaF));
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new IllegalArgumentException("Produto " + controle + " nao encontrado, inativo ou de outra loja.");
                            BigDecimal cadastro = rs.getBigDecimal("preco") == null ? BigDecimal.ZERO : rs.getBigDecimal("preco");
                            BigDecimal informado = Json.num(it, "preco");
                            BigDecimal unit = cadastro;
                            if (informado != null) {
                                if (informado.signum() <= 0) throw new IllegalArgumentException("Valor invalido no produto "
                                        + nvl(rs.getString("descricao")).trim() + ": informe um valor maior que zero.");
                                unit = informado.setScale(2, RoundingMode.HALF_UP);
                                if (unit.compareTo(cadastro.setScale(2, RoundingMode.HALF_UP)) != 0)
                                    alterados.add(controle + " " + nvl(rs.getString("descricao")).trim() + ": " + cadastro.setScale(2, RoundingMode.HALF_UP) + " -> " + unit);
                            }
                            if (unit.signum() <= 0) throw new IllegalArgumentException("Produto " + controle + " sem preco de venda: informe o valor.");
                            BigDecimal tot = unit.multiply(qtd).setScale(2, RoundingMode.HALF_UP);
                            total = total.add(tot);
                            String un = nvl(rs.getString("unidade")).trim();
                            // 1.23.0: texto do item na nota (codigo do produto no cliente, ex.: CH05823_28)
                            String texto = corta(Json.str(it, "codigoCliente").trim().replaceAll("\\s+", " "), 120);
                            itens.add(new Object[]{controle, nvl(rs.getString("descricao")), un.isEmpty() ? "UN" : un, qtd, unit, tot, texto});
                        }
                    }
                }

                // controle da venda do app
                Timestamp agora = new Timestamp(System.currentTimeMillis());
                int id;
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO app_venda (TERMINAL, COD_CLIENTE, NOME_CLIENTE, OPERADOR, "
                        + "FORMA_PAGAMENTO, VALOR_TOTAL, STATUS, OBSERVACAO, CRIADO, ATUALIZADO, CFOP, NATUREZA) "
                        + "VALUES ('APP',?,?,?,?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, idCliente);
                    ps.setString(2, corta(String.valueOf(cli.get("nome")), 120));
                    ps.setString(3, operador);
                    ps.setString(4, forma);
                    ps.setBigDecimal(5, total);
                    ps.setString(6, PRE_VENDA);
                    ps.setString(7, obs);
                    ps.setTimestamp(8, agora);
                    ps.setTimestamp(9, agora);
                    ps.setString(10, cfopVenda);
                    ps.setString(11, nat[2]);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) { k.next(); id = k.getInt(1); }
                }
                String terminal = "APP-" + id;
                try (PreparedStatement ps = c.prepareStatement("UPDATE app_venda SET TERMINAL=?, VENCIMENTO=? WHERE ID=?")) {
                    ps.setString(1, terminal);
                    ps.setString(2, vencCred == null ? null : vencCred.toString());
                    ps.setInt(3, id);
                    ps.executeUpdate();
                }

                // pre_vendas + baixa de estoque (igual PDV / orcamento)
                try (PreparedStatement ins = c.prepareStatement("INSERT INTO pre_vendas (IP_TERMINAL, COD_CLIENTE, COD_PRODUTO, QUANTIDADE, "
                        + "UNIDADE, PRECO_UNITARIO, VALOR_TOTAL, STATUS, OPERADOR, OBSERVACAO, DESCRICAO, PRODUTO, DATA_HORA) "
                        + "VALUES (?,?,?,?,?,?,?,'PENDENTE',?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
                     PreparedStatement est = c.prepareStatement("UPDATE produtos SET estoque = COALESCE(estoque,0) - ?, "
                             + "saldo_estoque = COALESCE(saldo_estoque,0) - ? WHERE controle = ?");
                     PreparedStatement txt = c.prepareStatement("INSERT INTO app_venda_item (ID_PRE_VENDA, APP_VENDA, TEXTO) VALUES (?,?,?)");
                     PreparedStatement mem = c.prepareStatement("REPLACE INTO app_codigo_cliente_produto (COD_CLIENTE, CONTROLE, TEXTO, ATUALIZADO) "
                             + "VALUES (?,?,?,?)")) {
                    for (Object[] it : itens) {
                        ins.setString(1, terminal);
                        ins.setInt(2, idCliente);
                        ins.setInt(3, (Integer) it[0]);
                        ins.setBigDecimal(4, (BigDecimal) it[3]);
                        ins.setString(5, corta((String) it[2], 10));
                        ins.setBigDecimal(6, (BigDecimal) it[4]);
                        ins.setBigDecimal(7, (BigDecimal) it[5]);
                        ins.setString(8, operador);
                        ins.setString(9, corta("APP VENDAS #" + id + (obs.isEmpty() ? "" : " - " + obs), 255));
                        ins.setString(10, corta((String) it[1], 255));
                        ins.setString(11, corta((String) it[1], 250));
                        ins.setTimestamp(12, agora);
                        ins.executeUpdate();   // um por vez: precisa do ID_PRE_VENDA de cada item
                        String texto = (String) it[6];
                        if (!texto.isEmpty()) {
                            try (ResultSet k = ins.getGeneratedKeys()) {
                                if (k.next()) {
                                    txt.setInt(1, k.getInt(1));
                                    txt.setInt(2, id);
                                    txt.setString(3, texto);
                                    txt.executeUpdate();
                                }
                            }
                            mem.setInt(1, idCliente);
                            mem.setInt(2, (Integer) it[0]);
                            mem.setString(3, texto);
                            mem.setTimestamp(4, agora);
                            mem.executeUpdate();
                        }
                        est.setBigDecimal(1, (BigDecimal) it[3]);
                        est.setBigDecimal(2, (BigDecimal) it[3]);
                        est.setInt(3, (Integer) it[0]);
                        // 1.27.0: produto com origem (barril de chopp): transfere da origem o que falta, antes da baixa
                        estoque.ProdutoOrigem.abastecer(c, (Integer) it[0], ((BigDecimal) it[3]).doubleValue(), estoque.Kardex.info()
                                .doc("APP VENDAS #" + id).usuario(usuario).origem("App de Vendas").pessoa(String.valueOf(cli.get("nome"))));
                        est.executeUpdate();
                    }
                }
                for (Object[] it : itens) {
                    estoque.Kardex.registrar(c, (Integer) it[0], -((BigDecimal) it[3]).doubleValue(), estoque.Kardex.VENDA_PDV,
                            estoque.Kardex.info().doc("APP VENDAS #" + id).usuario(usuario).origem("App de Vendas")
                                    .pessoa(String.valueOf(cli.get("nome"))));
                }
                c.commit();
                AgenteVendas.log("Venda #" + id + " (" + terminal + ") criada pelo app (" + usuario + "): cliente "
                        + idCliente + ", R$ " + total);
                if (!alterados.isEmpty())
                    AgenteVendas.log("Venda #" + id + ": valor alterado no celular por " + usuario + " (cadastro -> venda): " + String.join("; ", alterados));
                return detalhe(id);
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // ==================================================================
    // CONSULTA
    // ==================================================================

    /**
     * 1.24.2: a nota do app pode ser cancelada depois pelo sistema (CancelamentoNotaService grava CANCELADA na nfce_notas).
     * Aqui a venda do app acompanha: AUTORIZADA -> NFE_CANCELADA (com o motivo do cancelamento).
     */
    private static void conferirCanceladas(Connection c) {
        try (PreparedStatement ps = c.prepareStatement("UPDATE app_venda a JOIN nfce_notas n ON n.CHAVE = a.CHAVE "
                + "SET a.STATUS = ?, a.MENSAGEM = LEFT(CONCAT('NF-e cancelada no sistema. ', COALESCE(n.MOTIVO, '')), 500), a.ATUALIZADO = NOW() "
                + "WHERE a.STATUS = ? AND a.CHAVE IS NOT NULL AND a.CHAVE <> '' AND n.STATUS = 'CANCELADA'")) {
            ps.setString(1, NFE_CANCELADA);
            ps.setString(2, AUTORIZADA);
            int n = ps.executeUpdate();
            if (n > 0) AgenteVendas.log(n + " venda(s) do app com a NF-e cancelada no sistema.");
        } catch (Exception e) {
            // ex.: tabelas com collation diferente no JOIN - confere uma a uma as 300 vendas autorizadas mais recentes
            try (PreparedStatement sel = c.prepareStatement("SELECT ID, CHAVE FROM app_venda WHERE STATUS = ? AND CHAVE IS NOT NULL "
                    + "AND CHAVE <> '' ORDER BY ID DESC LIMIT 300");
                 PreparedStatement nota = c.prepareStatement("SELECT MOTIVO FROM nfce_notas WHERE CHAVE = ? AND STATUS = 'CANCELADA' LIMIT 1");
                 PreparedStatement upd = c.prepareStatement("UPDATE app_venda SET STATUS = ?, MENSAGEM = ?, ATUALIZADO = NOW() WHERE ID = ?")) {
                sel.setString(1, AUTORIZADA);
                try (ResultSet rs = sel.executeQuery()) {
                    while (rs.next()) {
                        nota.setString(1, rs.getString(2).trim());
                        try (ResultSet rn = nota.executeQuery()) {
                            if (!rn.next()) continue;
                            upd.setString(1, NFE_CANCELADA);
                            upd.setString(2, corta("NF-e cancelada no sistema. " + nvl(rn.getString(1)), 500));
                            upd.setInt(3, rs.getInt(1));
                            upd.executeUpdate();
                        }
                    }
                }
            } catch (Exception e2) {
                AgenteVendas.log("Conferir notas canceladas: " + ClienteAgente.msg(e2));
            }
        }
    }

    public static List<Map<String, Object>> listar(String usuario, boolean todas) throws Exception {
        garantirEstrutura();
        List<Map<String, Object>> l = new ArrayList<>();
        try (Connection c0 = conexao()) { conferirCanceladas(c0); }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM app_venda" + (todas ? "" : " WHERE OPERADOR = ?") + " ORDER BY ID DESC LIMIT 60")) {
            if (!todas) ps.setString(1, corta("APP:" + usuario, 50));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(resumo(rs));
            }
            // 1.29.1: CPF/CNPJ do cliente na lista (pela ficha do cadastro)
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (Map<String, Object> v : l) { int id = ((Number) v.get("clienteId")).intValue(); if (id > 0) ids.add(id); }
            Map<Integer, String> docs = new java.util.HashMap<>();
            if (!ids.isEmpty()) {
                StringBuilder in = new StringBuilder();
                for (Integer id : ids) in.append(in.length() == 0 ? "" : ",").append(id);
                try (PreparedStatement p2 = c.prepareStatement("SELECT id, cpf_cnpj FROM cadastro WHERE id IN (" + in + ")");
                     ResultSet r2 = p2.executeQuery()) {
                    while (r2.next()) docs.put(r2.getInt(1), ClienteAgente.dig(r2.getString(2)));
                } catch (Exception semDoc) {
                    // cadastro sem cpf_cnpj: a lista sai sem o documento
                }
            }
            for (Map<String, Object> v : l) v.put("documento", docs.getOrDefault(((Number) v.get("clienteId")).intValue(), ""));
        }
        return l;
    }

    public static Map<String, Object> detalhe(int id) throws Exception {
        garantirEstrutura();
        Map<String, Object> v;
        String terminal;
        try (Connection c = conexao()) {
            conferirCanceladas(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM app_venda WHERE ID = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    v = resumo(rs);
                    terminal = rs.getString("TERMINAL");
                }
            }
            List<Map<String, Object>> itens = new ArrayList<>();
            boolean aberta = false;
            try (PreparedStatement ps = c.prepareStatement("SELECT pv.COD_PRODUTO, pv.DESCRICAO, pv.QUANTIDADE, pv.UNIDADE, "
                    + "pv.PRECO_UNITARIO, pv.VALOR_TOTAL, pv.STATUS, p.ncm, ai.TEXTO FROM pre_vendas pv "
                    + "LEFT JOIN produtos p ON p.controle = pv.COD_PRODUTO "
                    + "LEFT JOIN app_venda_item ai ON ai.ID_PRE_VENDA = pv.ID_PRE_VENDA "
                    + "WHERE pv.IP_TERMINAL = ? ORDER BY pv.ID_PRE_VENDA")) {
                ps.setString(1, terminal);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String st = nvl(rs.getString("STATUS")).trim();
                        if ("PENDENTE".equalsIgnoreCase(st) || "EM_DIGITACAO".equalsIgnoreCase(st)) aberta = true;
                        String ncm = ClienteAgente.dig(rs.getString("ncm"));
                        itens.add(Json.obj("controle", rs.getInt("COD_PRODUTO"), "descricao", nvl(rs.getString("DESCRICAO")),
                                "quantidade", rs.getBigDecimal("QUANTIDADE"), "unidade", nvl(rs.getString("UNIDADE")),
                                "unitario", rs.getBigDecimal("PRECO_UNITARIO"), "total", rs.getBigDecimal("VALOR_TOTAL"),
                                "ncm", ncm, "ncmOk", EmissorNfceService.ncmValido(ncm),
                                "codigoCliente", nvl(rs.getString("TEXTO"))));
                    }
                }
            }
            v.put("itens", itens);
            // 1.31.3: Ordem de Entrega - observacao (gravada no "Entregar" / no app, ou a da nota) e datas da agenda
            long pedSis = ((Number) v.get("pedidoSistema")).longValue();
            if (pedSis > 0) {
                try {
                    visao.EntregaPedido.Entrega ent = visao.EntregaPedido.carregar(c, pedSis);
                    String obs = ent != null && !ent.observacoes.isEmpty() ? ent.observacoes : visao.PedidoA4.observacaoDaNota(c, pedSis);
                    v.put("obsOrdem", obs);
                    if (ent != null) {
                        if (String.valueOf(v.get("dataEntrega")).isEmpty() && ent.dataEntrega != null)
                            v.put("dataEntrega", visao.EntregaPedido.local(ent.dataEntrega).toString());
                        if (String.valueOf(v.get("dataRetirada")).isEmpty() && ent.dataRetirada != null)
                            v.put("dataRetirada", visao.EntregaPedido.local(ent.dataRetirada).toString());
                    }
                } catch (Exception semAgenda) {
                    v.put("obsOrdem", "");
                }
            }
            // venda fechada no caixa do sistema (sem passar pelo app)
            if (!aberta && PRE_VENDA.equals(v.get("status"))) {
                atualizar(id, FINALIZADA_CAIXA, "A venda foi finalizada ou cancelada no sistema.");
                v.put("status", FINALIZADA_CAIXA);
            }
        }
        String st = String.valueOf(v.get("status"));
        if (PRE_VENDA.equals(st) || ERRO.equals(st)) v.put("validacao", validar(id));
        return v;
    }

    private static Map<String, Object> resumo(ResultSet rs) throws SQLException {
        String st = rs.getString("STATUS");
        Map<String, Object> m = Json.obj(
                "id", rs.getInt("ID"),
                "terminal", rs.getString("TERMINAL"),
                "clienteId", rs.getInt("COD_CLIENTE"),
                "cliente", nvl(rs.getString("NOME_CLIENTE")),
                "operador", nvl(rs.getString("OPERADOR")).replaceFirst("^APP:", ""),
                "formaPagamento", nvl(rs.getString("FORMA_PAGAMENTO")),
                "total", rs.getBigDecimal("VALOR_TOTAL"),
                "status", st,
                "statusTexto", textoStatus(st),
                "numero", rs.getObject("NUMERO_NFE") == null ? null : rs.getInt("NUMERO_NFE"),
                "chave", nvl(rs.getString("CHAVE")),
                "protocolo", nvl(rs.getString("PROTOCOLO")),
                "emailEnviado", nvl(rs.getString("EMAIL_ENVIADO")),
                "enviarEmail", rs.getInt("ENVIAR_EMAIL") == 1,
                "mensagem", nvl(rs.getString("MENSAGEM")),
                "criado", rs.getTimestamp("CRIADO") == null ? "" : rs.getTimestamp("CRIADO").toString().substring(0, 16),
                "atualizado", rs.getTimestamp("ATUALIZADO") == null ? "" : rs.getTimestamp("ATUALIZADO").toString().substring(0, 16));
        m.put("cfop", nvl(rs.getString("CFOP")));
        m.put("natureza", nvl(rs.getString("NATUREZA")));
        m.put("emailDestino", nvl(rs.getString("EMAIL_DESTINO")));
        m.put("pedidoSistema", rs.getLong("ID_VENDA"));   // 1.23.0: 0 = sem pedido (sem Ordem de Entrega)
        java.time.LocalDate venc = dataIso(rs.getString("VENCIMENTO"));
        m.put("vencimento", venc == null ? "" : venc.toString());   // 1.30.0: vazio = dia da emissao
        m.put("dataEntrega", nvl(rs.getString("DATA_ENTREGA")));     // 1.31.1: Ordem de Entrega
        m.put("dataRetirada", nvl(rs.getString("DATA_RETIRADA")));
        return m;
    }

    /** 1.30.0: "aaaa-mm-dd" -> data; vazio ou invalido = null. */
    static java.time.LocalDate dataIso(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        try { return java.time.LocalDate.parse(s.trim()); } catch (Exception e) { return null; }
    }

    /** 1.30.0: vencimento do crediario escolhido no app (vazio = vence no dia da emissao). So antes da nota. */
    /** 1.31.2: troca a forma de pagamento (condicao da nota) antes da nota: pre-venda ou nota com erro. */
    public static Map<String, Object> gravarForma(int id, String forma, String usuario) throws Exception {
        String f = forma == null ? "" : forma.trim().toUpperCase();
        if (!FORMAS.contains(f)) throw new IllegalArgumentException("Forma de pagamento invalida. Use: " + String.join(", ", FORMAS) + ".");
        Venda v = venda(id);
        if (v == null) throw new IllegalArgumentException("Venda " + id + " nao encontrada.");
        if (!PRE_VENDA.equals(v.status) && !ERRO.equals(v.status))
            throw new IllegalArgumentException("A forma de pagamento so muda antes da nota (" + textoStatus(v.status) + ").");
        if (CREDIARIO.equals(f) && v.codCliente <= 1)
            throw new IllegalArgumentException("Crediario so para cliente identificado (nao para consumidor final).");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET FORMA_PAGAMENTO=?, VENCIMENTO=?, ATUALIZADO=NOW() WHERE ID=? AND STATUS IN (?,?)")) {
            ps.setString(1, f);
            ps.setString(2, CREDIARIO.equals(f) && v.vencimento != null ? v.vencimento.toString() : null);
            ps.setInt(3, id);
            ps.setString(4, PRE_VENDA);
            ps.setString(5, ERRO);
            ps.executeUpdate();
        }
        if (!f.equals(v.forma)) AgenteVendas.log("Venda #" + id + ": forma de pagamento " + v.forma + " -> " + f + " (" + usuario + ")");
        return Json.obj("ok", true, "mensagem", "Forma de pagamento: " + f + ".", "venda", detalhe(id));
    }

    private static java.util.Date data(String iso) {
        java.time.LocalDate d = dataIso(iso);
        return d == null ? null : java.sql.Date.valueOf(d);
    }

    /** 1.31.1: datas de entrega e de retirada que saem na Ordem de Entrega (aaaa-mm-dd; vazio = preencher a mao). */
    public static void gravarEntrega(int id, String entrega, String retirada) throws Exception {
        garantirEstrutura();
        String[] v = {entrega == null ? "" : entrega.trim(), retirada == null ? "" : retirada.trim()};
        for (String s : v) {
            if (!s.isEmpty() && dataIso(s) == null) throw new IllegalArgumentException("Data invalida: " + s);
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET DATA_ENTREGA=?, DATA_RETIRADA=? WHERE ID=?")) {
            ps.setString(1, v[0].isEmpty() ? null : v[0]);
            ps.setString(2, v[1].isEmpty() ? null : v[1]);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
        // pedido ja gravado no sistema: as datas vao tambem para a Agenda de Entregas (venda_entrega)
        Venda vd = venda(id);
        if (vd != null && vd.idVenda > 0) {
            visao.EntregaPedido.gravarDatas(vd.idVenda, dataIso(v[0]), dataIso(v[1]), "APP");
        }
    }

    /** 1.31.3: observacao que sai na Ordem de Entrega (fica gravada no pedido do sistema, como no "Entregar"). */
    public static void gravarObsOrdem(int id, String obs, String usuario) throws Exception {
        Venda vd = venda(id);
        if (vd == null || vd.idVenda <= 0) return;   // sem pedido no sistema ainda nao ha Ordem de Entrega
        visao.EntregaPedido.gravarObservacao(vd.idVenda, obs == null ? "" : obs.trim(), "APP:" + usuario);
    }

    /** 1.31.3: Agenda de Entregas do mes (aaaa-mm) para o app: entregas e retiradas por dia. */
    public static List<Map<String, Object>> agenda(String mes) throws Exception {
        java.time.YearMonth ym;
        try { ym = mes == null || mes.trim().isEmpty() ? java.time.YearMonth.now() : java.time.YearMonth.parse(mes.trim()); }
        catch (Exception e) { throw new IllegalArgumentException("Mes invalido (use aaaa-mm)."); }
        Map<Long, Integer> appPorPedido = new java.util.HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT ID, ID_VENDA FROM app_venda WHERE ID_VENDA > 0");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) appPorPedido.put(rs.getLong(2), rs.getInt(1));
        } catch (Exception semApp) { /* sem pedidos do app */ }
        List<Map<String, Object>> l = new ArrayList<>();
        for (visao.EntregaPedido.Marca m : visao.EntregaPedido.marcas(ym.atDay(1), ym.atEndOfMonth())) {
            Integer app = appPorPedido.get(m.pedido);
            l.add(Json.obj("dia", m.dia.toString(), "tipo", m.retirada ? "RETIRADA" : "ENTREGA", "pedido", m.pedido,
                    "appVenda", app == null ? 0 : app, "cliente", m.cliente, "endereco", m.endereco,
                    "observacoes", m.observacoes, "valor", BigDecimal.valueOf(m.valor).setScale(2, RoundingMode.HALF_UP),
                    "cancelado", m.status.toUpperCase().contains("CANCEL")));
        }
        return l;
    }

    public static void gravarVencimento(int id, String iso) throws Exception {
        garantirEstrutura();
        String s = iso == null ? "" : iso.trim();
        java.time.LocalDate d = null;
        if (!s.isEmpty()) {
            d = dataIso(s);
            if (d == null) throw new IllegalArgumentException("Vencimento invalido: " + s);
            if (d.isBefore(java.time.LocalDate.now())) throw new IllegalArgumentException("O vencimento nao pode ser antes de hoje.");
            if (d.isAfter(java.time.LocalDate.now().plusYears(2))) throw new IllegalArgumentException("Vencimento muito longe: " + s);
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET VENCIMENTO=? WHERE ID=? AND STATUS IN (?,?)")) {
            ps.setString(1, d == null ? null : d.toString());
            ps.setInt(2, id);
            ps.setString(3, PRE_VENDA);
            ps.setString(4, ERRO);
            ps.executeUpdate();
        }
    }

    static String textoStatus(String st) {
        if (st == null) return "";
        switch (st) {
            case PRE_VENDA: return "Pre-venda (aguardando nota)";
            case NA_FILA: return "Na fila para emitir";
            case EMITINDO: return "Emitindo na SEFAZ...";
            case AUTORIZADA: return "NF-e autorizada";
            case ERRO: return "Nota nao emitida";
            case CANCELADA: return "Cancelada";
            case NFE_CANCELADA: return "NF-e cancelada";
            case FINALIZADA_CAIXA: return "Finalizada no sistema";
            default: return st;
        }
    }

    // ==================================================================
    // VALIDACAO
    // ==================================================================

    /** Tudo o que precisa estar certo para pedir a nota. */
    public static Map<String, Object> validar(int id) throws Exception {
        List<String> pend = new ArrayList<>();
        List<String> avisos = new ArrayList<>();
        Venda v = venda(id);
        if (v == null) throw new IllegalArgumentException("Venda " + id + " nao encontrada.");

        boolean fiscalOk = true;
        try {
            ConfigFiscal.carregar();
        } catch (Throwable t) {
            fiscalOk = false;
            pend.add("Configuracao fiscal do emitente nao encontrada no computador do agente: " + ClienteAgente.msg(t));
        }
        if (fiscalOk && ConfigFiscal.CERT_PATH.isEmpty()) pend.add("Certificado A1 nao configurado no emitente (CERT_PATH).");
        else if (fiscalOk && !new File(ConfigFiscal.CERT_PATH).isFile()) pend.add("Certificado nao encontrado: " + ConfigFiscal.CERT_PATH);

        Map<String, Object> cli = ClienteAgente.cliente(v.codCliente);
        if (cli == null) {
            pend.add("Cliente " + v.codCliente + " nao existe mais.");
        } else {
            @SuppressWarnings("unchecked") List<String> pc = (List<String>) cli.get("pendencias");
            if (!pc.isEmpty()) pend.add("Ficha do cliente incompleta: " + String.join(", ", pc));
            if (String.valueOf(cli.get("email")).trim().isEmpty()) avisos.add("Cliente sem e-mail na ficha (a nota nao sera enviada por e-mail).");
        }
        if (!email.EmailAutomatico.configurado()) avisos.add("E-mail do sistema nao configurado: a nota nao sera enviada por e-mail.");
        if (CREDIARIO.equals(v.forma)) {
            if (v.codCliente <= 1) pend.add("Crediario so para cliente identificado (nao para consumidor final).");
            try {
                double saldo = new visao.ControleCrediarioService().obterSaldoConsolidado(v.codCliente);
                avisos.add("Crediario: o valor vai para a ficha do cliente depois da nota autorizada. Saldo devedor atual: R$ "
                        + BigDecimal.valueOf(saldo).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + ".");
            } catch (Throwable ignored) { }
        }

        List<Map<String, Object>> itensOk = new ArrayList<>();
        boolean aberta = itensAbertos(v.terminal) > 0;
        if (!aberta) pend.add("Os itens desta venda nao estao mais em aberto (finalizada ou cancelada no sistema).");
        if (fiscalOk && aberta) {
            try {
                List<ItemNfce> itens = new NfceRepository().carregarItens(v.codCliente, v.terminal);
                BigDecimal total = BigDecimal.ZERO;
                for (ItemNfce it : itens) {
                    total = total.add(it.valorTotal);
                    String nome = it.codProduto + " - " + it.descricao;
                    boolean ncmOk = EmissorNfceService.ncmValido(it.ncm);
                    if (!it.produtoCadastrado) pend.add("Produto nao cadastrado: " + nome);
                    else if (!ncmOk) pend.add("NCM invalido (" + nvl(it.ncm) + ") no produto " + nome + " - corrija o cadastro do produto.");
                    itensOk.add(Json.obj("produto", nome, "ncm", nvl(it.ncm), "ncmOk", ncmOk));
                }
                if (total.compareTo(v.total) != 0) avisos.add("Total dos itens R$ " + total + " (a venda foi alterada no sistema).");
            } catch (Exception e) {
                pend.add("Itens da venda nao encontrados em aberto (a venda foi finalizada ou cancelada no sistema?).");
            }
        }
        boolean statusOk = PRE_VENDA.equals(v.status) || ERRO.equals(v.status);
        if (!statusOk) pend.add("Situacao da venda: " + textoStatus(v.status));
        return Json.obj("podeEmitir", pend.isEmpty(), "pendencias", pend, "avisos", avisos, "itens", itensOk);
    }

    // ==================================================================
    // NOTA FISCAL: fila do agente emissor
    // ==================================================================

    public static Map<String, Object> solicitarNota(int id, boolean enviarEmail, String usuario) throws Exception {
        return solicitarNota(id, enviarEmail, "", usuario);
    }

    /**
     * @param emailInformado e-mail digitado no celular (vazio = e-mail da ficha do cliente).
     */
    public static Map<String, Object> solicitarNota(int id, boolean enviarEmail, String emailInformado, String usuario) throws Exception {
        return solicitarNota(id, enviarEmail, emailInformado, 0, false, usuario);
    }

    /**
     * 1.23.0: @param vias imprimir na loja assim que a nota for autorizada (0 = nao imprimir);
     *         @param ordem junto com a nota, a Ordem de Entrega (Pedido A4) do pedido.
     */
    public static Map<String, Object> solicitarNota(int id, boolean enviarEmail, String emailInformado, int vias, boolean ordem,
                                                    String usuario) throws Exception {
        garantirEstrutura();
        if (vias < 0 || vias > ImpressaoLoja.MAX_VIAS) throw new IllegalArgumentException("Numero de vias: de 1 a " + ImpressaoLoja.MAX_VIAS + ".");
        String email = emailInformado == null ? "" : emailInformado.trim();
        if (enviarEmail && !email.isEmpty() && !emailValido(email)) throw new IllegalArgumentException("E-mail invalido: " + email);
        Map<String, Object> val = validar(id);
        if (!Boolean.TRUE.equals(val.get("podeEmitir"))) {
            return Json.obj("ok", false, "mensagem", "A nota nao pode ser emitida ainda.", "validacao", val);
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET STATUS=?, ENVIAR_EMAIL=?, EMAIL_DESTINO=?, MENSAGEM=?, IMPRIMIR_VIAS=?, IMPRIMIR_ORDEM=?, "
                        + "ATUALIZADO=NOW() WHERE ID=? AND STATUS IN (?,?)")) {
            ps.setString(1, NA_FILA);
            ps.setInt(2, enviarEmail ? 1 : 0);
            ps.setString(3, enviarEmail && !email.isEmpty() ? corta(email, 150) : null);
            ps.setString(4, "Aguardando o agente emissor");
            ps.setInt(5, vias);
            ps.setInt(6, vias > 0 && ordem ? 1 : 0);
            ps.setInt(7, id);
            ps.setString(8, PRE_VENDA);
            ps.setString(9, ERRO);
            if (ps.executeUpdate() == 0) return Json.obj("ok", false, "mensagem", "A nota desta venda ja foi solicitada.");
        }
        AgenteVendas.log("Venda #" + id + ": nota solicitada pelo app (" + usuario + ")" + (enviarEmail ? " + e-mail" + (email.isEmpty() ? "" : " " + email) : "")
                + (vias > 0 ? " + imprimir " + vias + " via(s) na loja" + (ordem ? " com a Ordem de Entrega" : "") : ""));
        EMISSOR.submit(() -> emitir(id, usuario));
        return Json.obj("ok", true, "mensagem", "Nota na fila de emissao. Aguarde...", "venda", detalhe(id));
    }

    /** Executado pelo agente emissor (uma por vez). */
    private static void emitir(int id, String usuario) {
        try {
            Venda v = venda(id);
            if (v == null || !NA_FILA.equals(v.status)) return;
            if (itensAbertos(v.terminal) == 0) {
                atualizar(id, ERRO, "Os itens desta venda nao estao mais em aberto (finalizada ou cancelada no sistema). Nota NAO emitida.");
                return;
            }
            atualizar(id, EMITINDO, "Transmitindo para a SEFAZ...");
            ConfigFiscal.carregar();
            List<ItemNfce> itens = new NfceRepository().carregarItens(v.codCliente, v.terminal);
            BigDecimal total = BigDecimal.ZERO;
            for (ItemNfce it : itens) total = total.add(it.valorTotal);
            Map<String, Object> cli = ClienteAgente.cliente(v.codCliente);
            String doc = cli == null ? "" : ClienteAgente.dig(String.valueOf(cli.get("documento")));

            // 1.11.0: natureza escolhida no celular; CFOP conferido de novo pelo estado atual do cliente
            String[] nat = natureza(v.cfop.isEmpty() ? AgenteVendas.config().cfopPadrao : v.cfop);
            if (nat == null) nat = NATUREZAS[0];
            String cfop = cfopPeloEstado(nat, cli == null ? "" : String.valueOf(cli.get("uf")));
            EmissorNfeService emissor = EMISSORES.computeIfAbsent(id, k -> new EmissorNfeService());
            emissor.setNaturezaOperacao(v.natureza.isEmpty() ? nat[2] : v.natureza);
            emissor.setInformacaoAdicionalItens(textosDosItens(id));
            // 1.30.0: crediario sai com fatura/duplicata; sem data escolhida vence no dia da emissao
            emissor.setVencimentos(v.vencimento == null ? null : java.util.Collections.singletonList(v.vencimento));
            EmissorNfceService.Resultado r = emissor.emitir(v.codCliente, v.codCliente, v.terminal, doc,
                    cfop, v.forma, total.doubleValue());

            if (!r.autorizada) {
                String m = String.join("\n", r.erros).replace("aperte F12 de novo", "peca a nota de novo no app");
                atualizar(id, ERRO, m.isEmpty() ? "NF-e nao autorizada." : m);
                AgenteVendas.log("Venda #" + id + ": NF-e NAO emitida - " + m.replace('\n', ' '));
                return;
            }
            EMISSORES.remove(id);
            try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE app_venda SET STATUS=?, NUMERO_NFE=?, "
                    + "CHAVE=?, PROTOCOLO=?, ID_PEDIDO=?, CAMINHO_PDF=?, VALOR_TOTAL=?, MENSAGEM=?, CFOP=?, ATUALIZADO=NOW() WHERE ID=?")) {
                ps.setString(1, AUTORIZADA);
                ps.setInt(2, r.numero);
                ps.setString(3, r.chave);
                ps.setString(4, r.protocolo);
                ps.setInt(5, r.idPedido);
                ps.setString(6, r.pdf == null ? null : r.pdf.getAbsolutePath());
                ps.setBigDecimal(7, total);
                ps.setString(8, "NF-e " + r.numero + " autorizada. Protocolo " + r.protocolo);
                ps.setString(9, cfop);
                ps.setInt(10, id);
                ps.executeUpdate();
            }
            AgenteVendas.log("Venda #" + id + ": NF-e " + r.numero + " AUTORIZADA - chave " + r.chave);

            // 1.23.0: grava a venda no sistema (como o PDV) - chopeira vai para o cliente, Pedido A4, Painel
            try {
                registrarNoSistema(id, v, itens, cli, r, total, usuario);
            } catch (Throwable t) {
                acrescentarMensagem(id, "Venda nao gravada no sistema (equipamentos): " + ClienteAgente.msg(t));
                AgenteVendas.log("Venda #" + id + ": venda nao gravada no sistema - " + ClienteAgente.msg(t));
            }

            // 1.23.0: impressao na loja pedida junto com a nota (DANFE + Ordem de Entrega)
            if (v.imprimirVias > 0) {
                try {
                    ImpressaoLoja.pedir(id, v.imprimirVias, usuario, v.imprimirOrdem);
                } catch (Exception e) {
                    acrescentarMensagem(id, "Impressao na loja nao feita: " + ClienteAgente.msg(e));
                    AgenteVendas.log("Venda #" + id + ": impressao na loja nao feita - " + ClienteAgente.msg(e));
                }
            }
            if (v.enviarEmail) {
                try {
                    enviarEmail(id, v.emailDestino, usuario);
                } catch (Exception e) {
                    acrescentarMensagem(id, "E-mail nao enviado: " + ClienteAgente.msg(e));
                    AgenteVendas.log("Venda #" + id + ": e-mail nao enviado - " + ClienteAgente.msg(e));
                }
            }
        } catch (Throwable t) {
            AgenteVendas.log("Venda #" + id + ": erro na emissao - " + ClienteAgente.msg(t));
            try { atualizar(id, ERRO, "Erro na emissao: " + ClienteAgente.msg(t)); } catch (Exception ignored) { }
        }
    }

    /** Texto de cada item na nota (ID_PRE_VENDA -> texto). */
    static Map<Integer, String> textosDosItens(int idAppVenda) throws Exception {
        Map<Integer, String> m = new java.util.HashMap<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT ID_PRE_VENDA, TEXTO FROM app_venda_item WHERE APP_VENDA = ?")) {
            ps.setInt(1, idAppVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put(rs.getInt(1), nvl(rs.getString(2)));
            }
        }
        return m;
    }

    /**
     * 1.23.0: depois da NF-e autorizada, grava a venda do celular em vendas / itens_venda (igual ao PDV, sem caixa),
     * liga a nota a ela e roda o Controle de Equipamentos: a chopeira (produto com controle de unidades) vai para o
     * cliente, sai no Pedido A4 e a venda entra no Painel. So uma vez por venda do app (coluna ID_VENDA).
     */
    private static void registrarNoSistema(int id, Venda v, List<ItemNfce> itens, Map<String, Object> cli,
                                           EmissorNfceService.Resultado r, BigDecimal total, String usuario) throws Exception {
        long idVenda;
        try (Connection c = conexao()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT ID_VENDA FROM app_venda WHERE ID=?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getObject(1) != null && rs.getLong(1) > 0) return;   // ja gravada
                }
            }
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO vendas (id_caixa, id_cliente, nome_cliente, valor_total, "
                        + "forma_pagamento, eh_crediario, usuario, ip_terminal, data_venda) VALUES (NULL, ?, ?, ?, ?, ?, ?, ?, NOW())",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, v.codCliente);
                    ps.setString(2, corta(cli == null ? "" : String.valueOf(cli.get("nome")), 150));
                    ps.setBigDecimal(3, total);
                    ps.setString(4, v.forma);
                    ps.setBoolean(5, CREDIARIO.equals(v.forma));
                    ps.setString(6, corta("APP:" + usuario, 50));
                    ps.setString(7, corta(v.terminal, 45));
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        if (!k.next()) throw new SQLException("id da venda nao gerado");
                        idVenda = k.getLong(1);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO itens_venda (venda_id, codigo_produto, quantidade, "
                        + "valor_unitario, valor_total) VALUES (?, ?, ?, ?, ?)")) {
                    for (ItemNfce it : itens) {
                        ps.setLong(1, idVenda);
                        ps.setString(2, String.valueOf(it.codProduto));
                        ps.setBigDecimal(3, it.quantidade);
                        ps.setBigDecimal(4, it.valorUnitario);
                        ps.setBigDecimal(5, it.valorTotal);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE app_venda SET ID_VENDA=? WHERE ID=?")) {
                    ps.setLong(1, idVenda);
                    ps.setInt(2, id);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
            // 1.31.1: datas de entrega / retirada escolhidas no app vao para a Agenda de Entregas
            if (dataIso(v.entrega) != null || dataIso(v.retirada) != null) {
                try {
                    visao.EntregaPedido.gravarDatas(idVenda, dataIso(v.entrega), dataIso(v.retirada), "APP");
                } catch (Exception e) {
                    AgenteVendas.log("Venda #" + id + ": datas de entrega nao gravadas na agenda - " + ClienteAgente.msg(e));
                }
            }
            // o que acompanha a chopeira (ficha / kit, CO2 pelos litros do pedido) - igual ao PDV
            try {
                BigDecimal litros = estoque.KitEquipamentoRepository.litrosDaVenda(c, idVenda);
                java.util.Set<Long> feitos = new java.util.HashSet<>();
                for (ItemNfce it : itens) {
                    if (!feitos.add(it.codProduto)) continue;
                    String acomp = estoque.KitEquipamentoRepository.textoAcompanha(c, (int) it.codProduto, litros);
                    if (!acomp.isEmpty())
                        estoque.EquipamentoRepository.gravarAgendaDaVenda(idVenda, (int) it.codProduto, null, null, null, acomp);
                }
            } catch (Throwable t) {
                AgenteVendas.log("Venda #" + id + ": ficha do equipamento - " + ClienteAgente.msg(t));
            }
        }
        new NfceRepository().registrarVinculoVenda(idVenda, "55", ConfigFiscal.SERIE_NFE, r.numero, r.chave, r.idPedido);

        // ficha do cliente, igual ao PDV: crediario = debito; a vista (cliente identificado) = debito + pagamento
        String ficha = null;
        String operador = corta("APP:" + usuario, 50);
        if (CREDIARIO.equals(v.forma)) {
            ficha = new visao.ControleCrediarioService().registrarVendaCrediario(idVenda, v.codCliente, total.doubleValue(), operador)
                    ? "Lancado no crediario do cliente." : "ATENCAO: o lancamento no crediario falhou - lance na ficha do cliente.";
        } else if (v.codCliente > 1) {
            if (!new visao.ControleCrediarioService().registrarVendaAVista(idVenda, v.codCliente, total.doubleValue(), v.forma, operador))
                ficha = "Pedido nao lancado na ficha do cliente.";
        }

        estoque.VendaEquipamentoSync.Resultado eq = new estoque.VendaEquipamentoSync(corta("APP:" + usuario, 30)).sincronizar();
        estoque.EquipamentoRepository.aplicarAgendaDaVenda(idVenda);
        StringBuilder m = new StringBuilder("Pedido " + idVenda + " gravado no sistema.");
        if (ficha != null) m.append(' ').append(ficha);
        if (eq.erro != null) m.append(" Equipamentos: ").append(eq.erro);
        if (eq.enviadas > 0) m.append(" Equipamento(s) enviado(s) ao cliente: ").append(eq.enviadas).append('.');
        if (!eq.pendencias.isEmpty()) m.append(" Atencao: ").append(String.join("; ", eq.pendencias));
        acrescentarMensagem(id, m.toString());
        AgenteVendas.log("Venda #" + id + ": " + m);
    }

    // ==================================================================
    // DANFE / E-MAIL / CANCELAR
    // ==================================================================

    public static File danfe(int id) throws Exception {
        Venda v = venda(id);
        if (v == null || v.chave.isEmpty()) return null;
        if (!v.pdf.isEmpty() && new File(v.pdf).isFile()) return new File(v.pdf);
        return EmissorNfeService.pdfDaChave(v.chave);
    }

    /**
     * 1.23.0: Ordem de Entrega (Pedido A4) do pedido gravado no sistema para esta venda do app
     * - o mesmo documento do desktop (menu Pedido A4 / Ordem de Entrega). null = venda ainda sem pedido.
     */
    public static File ordemEntrega(int id) throws Exception {
        Venda v = venda(id);
        if (v == null || v.idVenda <= 0) return null;
        visao.PedidoA4.Pedido p = visao.PedidoA4.carregar(v.idVenda);
        // 1.31.1: datas de entrega / retirada informadas no app (vazias = linhas para preencher a mao)
        if (data(v.entrega) != null) p.dataEntrega = data(v.entrega);   // sem data no app: fica a do "Entregar" do sistema
        if (data(v.retirada) != null) p.dataRetirada = data(v.retirada);
        return visao.PedidoA4.gerarPdf(p, new File(visao.PedidoA4.pastaPdf(), "PEDIDO_" + v.idVenda + ".pdf"));
    }

    public static Map<String, Object> enviarEmail(int id, String emailInformado, String usuario) throws Exception {
        Venda v = venda(id);
        if (v == null) throw new IllegalArgumentException("Venda " + id + " nao encontrada.");
        if (!AUTORIZADA.equals(v.status)) throw new IllegalArgumentException("A NF-e desta venda ainda nao foi autorizada.");
        Map<String, Object> cli = ClienteAgente.cliente(v.codCliente);
        String emailFicha = cli == null ? "" : String.valueOf(cli.get("email")).trim();
        String para = emailInformado == null || emailInformado.trim().isEmpty() ? emailFicha : emailInformado.trim();
        if (para.isEmpty()) throw new IllegalArgumentException("O cliente nao tem e-mail na ficha. Informe o e-mail.");
        if (!para.matches("[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+")) throw new IllegalArgumentException("E-mail invalido: " + para);
        // e-mail novo e a ficha estava sem: grava na ficha do cliente
        if (emailFicha.isEmpty() && cli != null) {
            try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE cadastro SET email=? WHERE id=?")) {
                ps.setString(1, para);
                ps.setInt(2, v.codCliente);
                ps.executeUpdate();
            } catch (Exception e) {
                AgenteVendas.log("E-mail nao gravado na ficha do cliente " + v.codCliente + ": " + e.getMessage());
            }
        }
        File pdf = danfe(id);
        email.EnvioEmail.Documento d = email.EnvioEmail.documento(email.ConfigEmail.Tipo.NFE, String.valueOf(v.numero))
                .anexo(pdf)
                .anexo(email.EnvioEmail.xmlFiscal(v.chave, "nfe"))
                .cliente(v.codCliente, cli == null ? "" : String.valueOf(cli.get("nome")), para);
        if (d.anexos.isEmpty()) throw new IllegalStateException("DANFE / XML da NF-e nao encontrados no computador do agente.");
        String usado = email.EmailAutomatico.enviar(d, para, usuario);
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET EMAIL_ENVIADO=?, ATUALIZADO=NOW() WHERE ID=?")) {
            ps.setString(1, corta(usado, 150));
            ps.setInt(2, id);
            ps.executeUpdate();
        }
        AgenteVendas.log("Venda #" + id + ": NF-e " + v.numero + " enviada para " + usado);
        return Json.obj("ok", true, "mensagem", "NF-e enviada para " + usado, "venda", detalhe(id));
    }

    /** Cancela a pre-venda (antes da nota): devolve o estoque. */
    public static Map<String, Object> cancelar(int id, String usuario) throws Exception {
        Venda v = venda(id);
        if (v == null) throw new IllegalArgumentException("Venda " + id + " nao encontrada.");
        if (!PRE_VENDA.equals(v.status) && !ERRO.equals(v.status)) {
            throw new IllegalArgumentException("Nao e possivel cancelar: " + textoStatus(v.status) + ".");
        }
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                List<Object[]> itens = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT COD_PRODUTO, QUANTIDADE FROM pre_vendas WHERE IP_TERMINAL=? "
                        + "AND TRIM(STATUS) IN ('PENDENTE','EM_DIGITACAO') FOR UPDATE")) {
                    ps.setString(1, v.terminal);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) itens.add(new Object[]{rs.getInt(1), rs.getBigDecimal(2)});
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE pre_vendas SET STATUS='CANCELADO' WHERE IP_TERMINAL=? "
                        + "AND TRIM(STATUS) IN ('PENDENTE','EM_DIGITACAO')");
                     PreparedStatement est = c.prepareStatement("UPDATE produtos SET estoque = COALESCE(estoque,0) + ?, "
                             + "saldo_estoque = COALESCE(saldo_estoque,0) + ? WHERE controle = ?")) {
                    ps.setString(1, v.terminal);
                    ps.executeUpdate();
                    for (Object[] it : itens) {
                        est.setBigDecimal(1, (BigDecimal) it[1]);
                        est.setBigDecimal(2, (BigDecimal) it[1]);
                        est.setInt(3, (Integer) it[0]);
                        est.addBatch();
                    }
                    est.executeBatch();
                }
                for (Object[] it : itens) {
                    estoque.Kardex.registrar(c, (Integer) it[0], ((BigDecimal) it[1]).doubleValue(), estoque.Kardex.RETORNO_PDV,
                            estoque.Kardex.info().doc("APP VENDAS #" + id + " CANCELADA").usuario(usuario).origem("App de Vendas"));
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE app_venda SET STATUS=?, MENSAGEM=?, ATUALIZADO=NOW() WHERE ID=?")) {
                    ps.setString(1, CANCELADA);
                    ps.setString(2, "Cancelada pelo app (" + usuario + "). Estoque devolvido.");
                    ps.setInt(3, id);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        EMISSORES.remove(id);
        AgenteVendas.log("Venda #" + id + " cancelada pelo app (" + usuario + ")");
        return Json.obj("ok", true, "mensagem", "Venda cancelada e estoque devolvido.", "venda", detalhe(id));
    }

    /**
     * 1.31.0: exclui o pedido do app. So pedido sem nota: pre-venda (ou com erro na emissao), cancelada ou finalizada no
     * caixa do sistema. Pre-venda ainda aberta e cancelada antes (devolve o estoque). Nota autorizada, na fila ou
     * cancelada na SEFAZ nao se exclui (fica o historico fiscal).
     */
    public static Map<String, Object> excluir(int id, String usuario) throws Exception {
        Venda v = venda(id);
        if (v == null) throw new IllegalArgumentException("Pedido " + id + " nao encontrado.");
        boolean semNota = v.chave.isEmpty() && v.numero == 0;
        boolean aberta = PRE_VENDA.equals(v.status) || ERRO.equals(v.status);
        boolean pode = aberta || CANCELADA.equals(v.status) || FINALIZADA_CAIXA.equals(v.status);
        if (!pode || !semNota) {
            throw new IllegalArgumentException("Nao e possivel excluir: " + textoStatus(v.status)
                    + ". So se exclui pedido sem nota fiscal.");
        }
        if (aberta) cancelar(id, usuario);   // devolve o estoque e fecha os itens em pre_vendas
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM app_venda_item WHERE APP_VENDA=?")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM app_venda WHERE ID=?")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        EMISSORES.remove(id);
        AgenteVendas.log("Pedido #" + id + " (R$ " + v.total + ") excluido pelo app (" + usuario + ")");
        return Json.obj("ok", true, "mensagem", "Pedido #" + id + " excluido" + (aberta ? " e estoque devolvido." : "."));
    }

    // ==================================================================
    // AUXILIARES
    // ==================================================================

    static final class Venda {
        int id, codCliente, numero, imprimirVias;
        long idVenda;
        boolean imprimirOrdem;
        String terminal = "", status = "", forma = "", chave = "", pdf = "", cfop = "", natureza = "", emailDestino = "";
        java.time.LocalDate vencimento;   // 1.30.0: null = dia da emissao
        String entrega = "", retirada = "";   // 1.31.1: Ordem de Entrega (aaaa-mm-dd)
        BigDecimal total = BigDecimal.ZERO;
        boolean enviarEmail;
    }

    static Venda venda(int id) throws Exception {
        garantirEstrutura();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM app_venda WHERE ID=?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Venda v = new Venda();
                v.id = id;
                v.codCliente = rs.getInt("COD_CLIENTE");
                v.terminal = nvl(rs.getString("TERMINAL"));
                v.status = nvl(rs.getString("STATUS"));
                v.forma = nvl(rs.getString("FORMA_PAGAMENTO"));
                v.chave = nvl(rs.getString("CHAVE"));
                v.pdf = nvl(rs.getString("CAMINHO_PDF"));
                v.numero = rs.getInt("NUMERO_NFE");
                v.total = rs.getBigDecimal("VALOR_TOTAL") == null ? BigDecimal.ZERO : rs.getBigDecimal("VALOR_TOTAL");
                v.enviarEmail = rs.getInt("ENVIAR_EMAIL") == 1;
                v.cfop = nvl(rs.getString("CFOP"));
                v.natureza = nvl(rs.getString("NATUREZA"));
                v.emailDestino = nvl(rs.getString("EMAIL_DESTINO"));
                v.idVenda = rs.getLong("ID_VENDA");
                v.imprimirVias = rs.getInt("IMPRIMIR_VIAS");
                v.imprimirOrdem = rs.getInt("IMPRIMIR_ORDEM") == 1;
                v.vencimento = dataIso(rs.getString("VENCIMENTO"));
                v.entrega = nvl(rs.getString("DATA_ENTREGA"));
                v.retirada = nvl(rs.getString("DATA_RETIRADA"));
                return v;
            }
        }
    }

    /**
     * Quantos itens desta venda do app ainda estao em aberto na pre_vendas.
     * IMPORTANTE: o NfceRepository.carregarItens, quando nao acha itens no terminal, procura os itens do
     * mesmo cliente em QUALQUER terminal. Por isso o agente so chama a emissao se este numero for > 0,
     * para nunca emitir a nota de uma venda que o cliente fez no PDV.
     */
    static int itensAbertos(String terminal) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM pre_vendas WHERE IP_TERMINAL = ? AND TRIM(STATUS) IN ('PENDENTE','EM_DIGITACAO')")) {
            ps.setString(1, terminal);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }

    private static void atualizar(int id, String status, String mensagem) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET STATUS=?, MENSAGEM=?, ATUALIZADO=NOW() WHERE ID=?")) {
            ps.setString(1, status);
            ps.setString(2, mensagem);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    private static void acrescentarMensagem(int id, String m) {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE app_venda SET MENSAGEM=CONCAT(COALESCE(MENSAGEM,''), ?), ATUALIZADO=NOW() WHERE ID=?")) {
            ps.setString(1, "\n" + m);
            ps.setInt(2, id);
            ps.executeUpdate();
        } catch (Exception ignored) { }
    }

    private static void carregarFiscalSemErro() {
        try { ConfigFiscal.carregar(); } catch (Throwable ignored) { }
    }

    private static String nvl(String s) { return s == null ? "" : s; }

    private static String corta(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }
}
