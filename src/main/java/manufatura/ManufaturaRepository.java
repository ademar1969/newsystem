package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.34.0 - MANUFATURA (fábrica de cerveja).
 *
 * Tabelas próprias (prefixo fab_), sem alterar a tabela produtos:
 *  - fab_insumo / fab_insumo_mov : cadastro e estoque dos insumos (malte, lúpulo, fermento, água, embalagens...)
 *  - fab_produto / fab_formula_item : produto fabricado e sua fórmula (composição por lote)
 *  - fab_parametro : custos indiretos (hora homem, kWh, aluguel, despesas fixas, produção mensal, margem)
 *  - fab_lote / fab_lote_insumo : lote de fabricação (produção -> quarentena -> liberado / reprovado)
 *
 * Quando o lote é LIBERADO da quarentena, a cerveja entra no estoque do produto de venda ligado
 * (produtos.controle) com ficha Kardex ENTRADA_PRODUCAO.
 */
public class ManufaturaRepository {

    // ---- status do lote
    public static final String PRODUCAO = "PRODUCAO";
    public static final String QUARENTENA = "QUARENTENA";
    public static final String LIBERADO = "LIBERADO";
    public static final String REPROVADO = "REPROVADO";
    public static final String CANCELADO = "CANCELADO";

    public static final String[] CATEGORIAS = {"MALTE", "LUPULO", "FERMENTO", "AGUA", "ADJUNTO", "QUIMICO",
            "EMBALAGEM", "OUTROS"};
    public static final String[] ETAPAS = {"BRASSAGEM", "FERVURA", "FERMENTACAO", "MATURACAO", "ENVASE"};

    // ---- parâmetros de custo
    public static final String P_HORA_HOMEM = "valor_hora_homem";
    public static final String P_KWH = "valor_kwh";
    public static final String P_ALUGUEL = "aluguel_mensal";
    public static final String P_FIXOS = "despesas_fixas_mensal";
    public static final String P_PRODUCAO_MENSAL = "producao_mensal_litros";
    public static final String P_MARGEM = "margem_lucro_pct";
    /** 0 = custo médio (padrão), 1 = último preço de compra: custo dos insumos na ficha e nos lotes. */
    public static final String P_BASE_CUSTO = "base_custo_insumo";
    /** Número do lote: 0 = L2026-0001 (sequência do ano), 1 = PIL-261209-01 (sigla + data da brassagem + sequência do dia), 2 = 26343-01 (ano + dia juliano). */
    /** Base do custo dos insumos (parâmetro base_custo_insumo). */
    public static final int BASE_MEDIO = 0, BASE_ULTIMO = 1, BASE_MAIOR = 2, BASE_DIGITADO = 3;
    public static final String[] NOMES_BASE = {"Custo médio", "Último preço de compra", "Maior preço de compra", "Valor digitado no insumo"};

    public static final String P_FORMATO_LOTE = "formato_numero_lote";
    /** 1 = quando acaba o tempo da etapa, o lote passa sozinho para o próximo tanque livre (trilha de produção). */
    public static final String P_AVANCO_AUTO = "avanco_automatico_tanques";

    private static volatile boolean estruturaOk = false;

    // =====================================================================
    // MODELOS
    // =====================================================================
    public static class Insumo {
        public int id;
        public String codigo = "", descricao = "", categoria = "OUTROS", unidade = "KG", fornecedor = "";
        public Integer controleProduto;          // produto do sistema que chega pelas notas de entrada
        public String descricaoProdutoSistema = "";
        public double fatorNota = 1;             // quantidade do insumo por unidade do produto (ex.: saco 25 KG = 25)
        public double custoUnitario, estoque, estoqueMinimo;
        public double ultimoCusto;               // último preço de compra (entrada ou nota)
        public Date dataUltimoCusto;
        public String origem = "", grupo = "", perfil = "";   // lúpulos: país, grupo (região / fornecedor), perfil sensorial
        public Date validade;                    // validade do insumo em estoque

        /** Custo pela base escolhida; sem último preço registrado usa o médio. */
        public double maiorCusto;                // maior preço de compra já pago
        public double custoDigitado;             // valor digitado para a ficha de custo
        public String obsCusto = "";             // de onde veio o valor digitado (ex.: pesquisa de preço)

        public double custo(boolean ultimo) { return custo(ultimo ? BASE_ULTIMO : BASE_MEDIO); }

        /** Custo pela base escolhida; sem o valor daquela base, usa o custo médio. */
        public double custo(int base) {
            if (base == BASE_ULTIMO && ultimoCusto > 0) return ultimoCusto;
            if (base == BASE_MAIOR && maiorCusto > 0) return maiorCusto;
            if (base == BASE_DIGITADO && custoDigitado > 0) return custoDigitado;
            return custoUnitario;
        }
        public boolean ativo = true;

        @Override public String toString() { return descricao + " (" + unidade + ")"; }
    }

    public static class Produto {
        public int id;
        public String codigo = "", descricao = "", estilo = "", obs = "";
        public double volumeLote = 100, litrosPorUnidade = 1, rendimentoPct = 100, horasHomemLote, kwhLote;
        public int diasFermentacao, diasMaturacao, diasQuarentena;
        public int diasValidade = 180;           // validade da cerveja a partir do envase
        public String sigla = "";               // 2 a 6 letras para o número do lote (PIL, IPA, OCE)
        public Integer fichaModeloId;            // modelo de ficha de custo (null = Custos Indiretos)
        public String fichaModeloNome = "";
        public double horasBrassagem = 6, horasResfriamento = 1;   // tempo médio das etapas quentes (trilha de produção)
        public Integer controleProduto;          // produto de venda (tabela produtos) que recebe o estoque
        public String descricaoProdutoVenda = "";
        public boolean ativo = true;

        @Override public String toString() { return descricao; }
    }

    public static class ItemFormula {
        public int id, insumoId;
        public String insumo = "", unidade = "", categoria = "", etapa = "BRASSAGEM";
        public double quantidade, custoUnitario;
        public double custoMedio, ultimoCusto, maiorCusto, custoDigitado;

        public double total() { return arred2(quantidade * custoUnitario); }
    }

    /** Linha da ficha de custo (planilha detalhada). */
    public static class LinhaCusto {
        public String grupo, descricao, unidade;
        public double quantidade, valorUnitario, total;
        public double pct;   // % do custo total

        LinhaCusto(String grupo, String descricao, String unidade, double quantidade, double valorUnitario) {
            this.grupo = grupo; this.descricao = descricao; this.unidade = unidade;
            this.quantidade = quantidade; this.valorUnitario = valorUnitario;
            this.total = arred2(quantidade * valorUnitario);
        }
    }

    public static class FichaCusto {
        public Produto produto;
        public double volumeLote, litrosProduzidos, unidades;
        public final List<LinhaCusto> linhas = new ArrayList<>();
        public double insumos, maoDeObra, energia, aluguel, fixos, total;
        public double custoLitro, custoUnidade, margemPct, precoSugeridoLitro, precoSugeridoUnidade;
        public boolean ultimoPreco;   // compatibilidade: base == BASE_ULTIMO
        public int base;              // BASE_MEDIO, BASE_ULTIMO, BASE_MAIOR ou BASE_DIGITADO
        public String modelo = "";    // nome do modelo de ficha usado ("" = Custos Indiretos)
    }

    public static class Lote {
        public int id, produtoId;
        public String numero = "", produto = "", status = PRODUCAO, usuario = "", obs = "", motivoReprovacao = "";
        public Date dataInicio, dataQuarentena, liberacaoPrevista, dataLiberacao;
        public Date dataValidade;
        public double litrosDescartados;
        public double volumePrevisto, volumeReal, horasHomem, kwh, unidades;
        public double custoInsumos, custoMaoObra, custoEnergia, custoRateio, custoTotal, custoLitro;
        public String liberadoPor = "", documentoEstoque = "";
    }

    // =====================================================================
    // ESTRUTURA + DADOS INICIAIS
    // =====================================================================
    Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
        garantirEstrutura(c);
        return c;
    }

    public static synchronized void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_insumo ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, codigo VARCHAR(30) NULL, descricao VARCHAR(120) NOT NULL,"
                    + " categoria VARCHAR(20) NOT NULL DEFAULT 'OUTROS', unidade VARCHAR(10) NOT NULL DEFAULT 'KG',"
                    + " custo_unitario DECIMAL(15,4) NOT NULL DEFAULT 0, estoque DECIMAL(15,3) NOT NULL DEFAULT 0,"
                    + " estoque_minimo DECIMAL(15,3) NOT NULL DEFAULT 0, fornecedor VARCHAR(120) NULL,"
                    + " ativo TINYINT(1) NOT NULL DEFAULT 1, KEY idx_fab_insumo_desc (descricao))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_insumo_mov ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY, insumo_id INT NOT NULL,"
                    + " data_hora DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, tipo VARCHAR(20) NOT NULL,"
                    + " quantidade DECIMAL(15,3) NOT NULL, custo_unitario DECIMAL(15,4) NULL,"
                    + " saldo_anterior DECIMAL(15,3) NULL, saldo_posterior DECIMAL(15,3) NULL,"
                    + " documento VARCHAR(80) NULL, lote_id INT NULL, usuario VARCHAR(60) NULL, obs VARCHAR(200) NULL,"
                    + " KEY idx_fab_mov_insumo (insumo_id, data_hora), KEY idx_fab_mov_lote (lote_id))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_produto ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, codigo VARCHAR(30) NULL, descricao VARCHAR(120) NOT NULL,"
                    + " estilo VARCHAR(60) NULL, volume_lote DECIMAL(15,3) NOT NULL DEFAULT 100,"
                    + " litros_por_unidade DECIMAL(15,3) NOT NULL DEFAULT 1, rendimento_pct DECIMAL(7,2) NOT NULL DEFAULT 100,"
                    + " horas_homem_lote DECIMAL(10,2) NOT NULL DEFAULT 0, kwh_lote DECIMAL(12,2) NOT NULL DEFAULT 0,"
                    + " dias_fermentacao INT NOT NULL DEFAULT 0, dias_maturacao INT NOT NULL DEFAULT 0,"
                    + " dias_quarentena INT NOT NULL DEFAULT 0, controle_produto INT NULL, obs VARCHAR(500) NULL,"
                    + " ativo TINYINT(1) NOT NULL DEFAULT 1)");
            st.execute("CREATE TABLE IF NOT EXISTS fab_formula_item ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, produto_id INT NOT NULL, insumo_id INT NOT NULL,"
                    + " quantidade DECIMAL(15,4) NOT NULL, etapa VARCHAR(20) NOT NULL DEFAULT 'BRASSAGEM',"
                    + " KEY idx_fab_formula (produto_id))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_parametro ("
                    + " chave VARCHAR(40) NOT NULL PRIMARY KEY, valor DECIMAL(15,4) NOT NULL DEFAULT 0,"
                    + " descricao VARCHAR(150) NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS fab_lote ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, numero VARCHAR(20) NOT NULL, produto_id INT NOT NULL,"
                    + " status VARCHAR(15) NOT NULL DEFAULT 'PRODUCAO', data_inicio DATETIME NOT NULL,"
                    + " volume_previsto DECIMAL(15,3) NOT NULL, volume_real DECIMAL(15,3) NULL,"
                    + " horas_homem DECIMAL(10,2) NULL, kwh DECIMAL(12,2) NULL, unidades DECIMAL(15,3) NULL,"
                    + " data_quarentena DATETIME NULL, liberacao_prevista DATE NULL, data_liberacao DATETIME NULL,"
                    + " custo_insumos DECIMAL(15,2) NULL, custo_mao_obra DECIMAL(15,2) NULL, custo_energia DECIMAL(15,2) NULL,"
                    + " custo_rateio DECIMAL(15,2) NULL, custo_total DECIMAL(15,2) NULL, custo_litro DECIMAL(15,4) NULL,"
                    + " usuario VARCHAR(60) NULL, liberado_por VARCHAR(60) NULL, motivo_reprovacao VARCHAR(300) NULL,"
                    + " documento_estoque VARCHAR(80) NULL, obs VARCHAR(500) NULL,"
                    + " UNIQUE KEY uk_fab_lote_numero (numero), KEY idx_fab_lote_status (status))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_lote_insumo ("
                    + " lote_id INT NOT NULL, insumo_id INT NOT NULL, quantidade DECIMAL(15,4) NOT NULL,"
                    + " custo_unitario DECIMAL(15,4) NOT NULL, PRIMARY KEY (lote_id, insumo_id))");
            // insumo ligado ao produto do sistema (notas de entrada) e itens de nota ja importados
            adicionarColuna(c, st, "fab_insumo", "controle_produto", "INT NULL");
            adicionarColuna(c, st, "fab_insumo", "fator_nota", "DECIMAL(15,4) NOT NULL DEFAULT 1");
            adicionarColuna(c, st, "fab_insumo", "data_ultimo_custo", "DATETIME NULL");
            if (adicionarColuna(c, st, "fab_insumo", "ultimo_custo", "DECIMAL(15,4) NOT NULL DEFAULT 0")) {
                st.executeUpdate("UPDATE fab_insumo SET ultimo_custo = custo_unitario");   // começa igual ao médio
            }
            if (adicionarColuna(c, st, "fab_insumo", "maior_custo", "DECIMAL(15,4) NOT NULL DEFAULT 0")) {
                st.executeUpdate("UPDATE fab_insumo SET maior_custo = GREATEST(custo_unitario, ultimo_custo)");
            }
            adicionarColuna(c, st, "fab_insumo", "custo_digitado", "DECIMAL(15,4) NOT NULL DEFAULT 0");
            adicionarColuna(c, st, "fab_insumo", "obs_custo", "VARCHAR(200) NULL");
            st.execute("CREATE TABLE IF NOT EXISTS fab_insumo_compra ("
                    + " id BIGINT AUTO_INCREMENT PRIMARY KEY, insumo_id INT NOT NULL, data_hora DATETIME NOT NULL,"
                    + " fornecedor VARCHAR(120) NULL, cnpj VARCHAR(14) NULL, documento VARCHAR(80) NULL,"
                    + " quantidade DECIMAL(15,3) NOT NULL, custo_unitario DECIMAL(15,4) NOT NULL, origem VARCHAR(15) NULL,"
                    + " usuario VARCHAR(60) NULL, KEY idx_fab_compra (insumo_id, data_hora))");
            adicionarColuna(c, st, "fab_insumo", "origem", "VARCHAR(40) NULL");
            adicionarColuna(c, st, "fab_insumo", "grupo", "VARCHAR(60) NULL");
            adicionarColuna(c, st, "fab_insumo", "perfil", "VARCHAR(250) NULL");
            adicionarColuna(c, st, "fab_insumo", "validade", "DATE NULL");
            adicionarColuna(c, st, "fab_produto", "dias_validade", "INT NOT NULL DEFAULT 180");
            adicionarColuna(c, st, "fab_lote", "data_validade", "DATE NULL");
            adicionarColuna(c, st, "fab_produto", "ficha_modelo_id", "INT NULL");
            adicionarColuna(c, st, "fab_produto", "horas_brassagem", "DECIMAL(7,2) NOT NULL DEFAULT 6");
            adicionarColuna(c, st, "fab_produto", "horas_resfriamento", "DECIMAL(7,2) NOT NULL DEFAULT 1");
            if (adicionarColuna(c, st, "fab_produto", "sigla", "VARCHAR(8) NULL")) {
                st.executeUpdate("UPDATE fab_produto SET sigla = CASE codigo WHEN 'CRV-PILSEN' THEN 'PIL' WHEN 'CRV-PIL-OCE' THEN 'OCE'"
                        + " WHEN 'CRV-PIL-CIT' THEN 'CIT' ELSE NULL END");
            }
            adicionarColuna(c, st, "fab_lote", "litros_descartados", "DECIMAL(15,3) NOT NULL DEFAULT 0");
            st.execute("CREATE TABLE IF NOT EXISTS fab_insumo_nota ("
                    + " id_nota_entrada INT NOT NULL, n_item INT NOT NULL, insumo_id INT NOT NULL,"
                    + " quantidade DECIMAL(15,3) NOT NULL, custo_unitario DECIMAL(15,4) NOT NULL,"
                    + " data_hora DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, usuario VARCHAR(60) NULL,"
                    + " PRIMARY KEY (id_nota_entrada, n_item))");
        }
        popularDadosIniciais(c);
        CatalogoLupulos.popular(c);        // lúpulos por origem e fórmulas variantes (uma vez)
        CatalogoMaltes.popular(c);         // maltes, fermento Ale e fórmula IPA (uma vez)
        CatalogoLupulos.precosReferencia(c);   // preço de referência dos lúpulos (pesquisa 09/12/2026)
        ProducaoRepository.garantir(c);    // descarte
        EntradaDocumentoRepository.garantir(c);   // entrada de insumo por XML, PDF ou cupom
        CustosRepository.garantir(c);             // contas de consumo e hora homem
        FichaModeloRepository.garantir(c);        // modelos de ficha de custo
        FabricaRepository.garantir(c);   // caldeira e tanques
        estruturaOk = true;
    }

    /** @return true se a coluna foi criada agora. */
    private static boolean adicionarColuna(Connection c, Statement st, String tabela, String coluna, String tipo)
            throws SQLException {
        try (ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, tabela, coluna)) {
            if (rs.next()) return false;
        }
        st.execute("ALTER TABLE " + tabela + " ADD COLUMN " + coluna + " " + tipo);
        return true;
    }

    /** Parâmetros de custo e a fórmula básica de cerveja (malte, lúpulo, fermento e água), só se estiver vazio. */
    private static void popularDadosIniciais(Connection c) throws SQLException {
        parametroPadrao(c, P_HORA_HOMEM, 25.00, "Valor da hora homem (R$/h, com encargos)");
        parametroPadrao(c, P_KWH, 0.95, "Valor do kWh da energia elétrica (R$)");
        parametroPadrao(c, P_ALUGUEL, 5000.00, "Aluguel mensal da fábrica (R$)");
        parametroPadrao(c, P_FIXOS, 1500.00, "Outras despesas fixas mensais: água, gás, limpeza, contador (R$)");
        parametroPadrao(c, P_PRODUCAO_MENSAL, 10000.00, "Produção mensal média (litros) para ratear aluguel e fixos");
        parametroPadrao(c, P_MARGEM, 100.00, "Margem sobre o custo para o preço sugerido (%)");
        parametroPadrao(c, P_BASE_CUSTO, 0, "Base do custo dos insumos na ficha e nos lotes: 0 = custo médio, 1 = último preço de compra");
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_parametro SET descricao = ? WHERE chave = ?")) {
            ps.setString(1, "Base do custo dos insumos (padrão): 0 = custo médio, 1 = último preço, 2 = maior preço de compra, 3 = valor digitado no insumo");
            ps.setString(2, P_BASE_CUSTO);
            ps.executeUpdate();
        }
        parametroPadrao(c, P_FORMATO_LOTE, 1, "Número do lote: 0 = L2026-0001 | 1 = SIGLA-AAMMDD-NN, ex. PIL-261209-01 (recomendado) | 2 = AADDD-NN (dia juliano)");
        parametroPadrao(c, P_AVANCO_AUTO, 1, "Trilha de produção: 1 = ao acabar o tempo da etapa o lote passa sozinho para o próximo tanque livre; 0 = só avisa");

        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM fab_produto")) {
            if (rs.next() && rs.getInt(1) > 0) return;
        }
        int malte = inserirInsumoInicial(c, "MAL-001", "MALTE PILSEN", "MALTE", "KG", 6.50, 500, 100);
        int lupulo = inserirInsumoInicial(c, "LUP-001", "LUPULO SAAZ (PELLET)", "LUPULO", "KG", 250.00, 5, 1);
        int fermento = inserirInsumoInicial(c, "FER-001", "FERMENTO LAGER SECO", "FERMENTO", "KG", 900.00, 2, 0.5);
        int agua = inserirInsumoInicial(c, "AGU-001", "AGUA TRATADA", "AGUA", "M3", 12.00, 0, 0);

        int prod;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_produto (codigo, descricao, estilo, volume_lote,"
                + " litros_por_unidade, rendimento_pct, horas_homem_lote, kwh_lote, dias_fermentacao, dias_maturacao,"
                + " dias_quarentena, obs) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, "CRV-PILSEN");
            ps.setString(2, "CERVEJA PILSEN - FORMULA BASICA");
            ps.setString(3, "Pilsen / Lager");
            ps.setDouble(4, 500);
            ps.setDouble(5, 1);
            ps.setDouble(6, 92);
            ps.setDouble(7, 12);
            ps.setDouble(8, 180);
            ps.setInt(9, 7);
            ps.setInt(10, 14);
            ps.setInt(11, 7);
            ps.setString(12, "Fórmula básica de exemplo (lote de 500 L): malte, lúpulo, fermento e água. "
                    + "Ajuste quantidades e custos para a sua receita.");
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); prod = rs.getInt(1); }
        }
        inserirItemFormula(c, prod, agua, 0.65, "BRASSAGEM");
        inserirItemFormula(c, prod, malte, 100, "BRASSAGEM");
        inserirItemFormula(c, prod, lupulo, 1.0, "FERVURA");
        inserirItemFormula(c, prod, fermento, 0.5, "FERMENTACAO");
    }

    private static void parametroPadrao(Connection c, String chave, double valor, String desc) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO fab_parametro (chave, valor, descricao) VALUES (?,?,?)")) {
            ps.setString(1, chave);
            ps.setDouble(2, valor);
            ps.setString(3, desc);
            ps.executeUpdate();
        }
    }

    static int inserirInsumoInicial(Connection c, String cod, String desc, String cat, String un,
                                            double custo, double estoque, double minimo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_insumo (codigo, descricao, categoria, unidade,"
                + " custo_unitario, estoque, estoque_minimo, ultimo_custo) VALUES (?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, cod);
            ps.setString(2, desc);
            ps.setString(3, cat);
            ps.setString(4, un);
            ps.setDouble(5, custo);
            ps.setDouble(6, estoque);
            ps.setDouble(7, minimo);
            ps.setDouble(8, custo);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                int id = rs.getInt(1);
                if (estoque > 0) movimentoInsumo(c, id, "SALDO_INICIAL", estoque, custo, 0, estoque,
                        "CARGA INICIAL", null, "SISTEMA", "Dados iniciais da Manufatura");
                return id;
            }
        }
    }

    static void inserirItemFormula(Connection c, int prod, int insumo, double qtd, String etapa)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO fab_formula_item (produto_id, insumo_id, quantidade, etapa) VALUES (?,?,?,?)")) {
            ps.setInt(1, prod);
            ps.setInt(2, insumo);
            ps.setDouble(3, qtd);
            ps.setString(4, etapa);
            ps.executeUpdate();
        }
    }

    // =====================================================================
    // PARÂMETROS
    // =====================================================================
    /** chave -> {valor, descricao} na ordem de cadastro. */
    public Map<String, Object[]> parametros() throws SQLException {
        Map<String, Object[]> m = new LinkedHashMap<>();
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT chave, valor, descricao FROM fab_parametro")) {
            while (rs.next()) m.put(rs.getString(1), new Object[]{rs.getDouble(2), rs.getString(3)});
        }
        // ordem fixa para a tela
        Map<String, Object[]> ord = new LinkedHashMap<>();
        for (String k : new String[]{P_HORA_HOMEM, P_KWH, P_ALUGUEL, P_FIXOS, P_PRODUCAO_MENSAL, P_MARGEM, P_BASE_CUSTO, P_FORMATO_LOTE, P_AVANCO_AUTO}) {
            if (m.containsKey(k)) ord.put(k, m.remove(k));
        }
        ord.putAll(m);
        return ord;
    }

    public void salvarParametro(String chave, double valor) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE fab_parametro SET valor = ? WHERE chave = ?")) {
            ps.setDouble(1, valor);
            ps.setString(2, chave);
            ps.executeUpdate();
        }
    }

    static double parametro(Connection c, String chave) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT valor FROM fab_parametro WHERE chave = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getDouble(1) : 0; }
        }
    }

    // =====================================================================
    // INSUMOS
    // =====================================================================
    public List<Insumo> insumos(String filtro, boolean soAtivos) throws SQLException {
        List<Insumo> l = new ArrayList<>();
        String f = filtro == null ? "" : filtro.trim();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT f.*, p.descricao AS desc_sistema FROM fab_insumo f"
                + " LEFT JOIN produtos p ON p.controle = f.controle_produto WHERE 1=1"
                + (soAtivos ? " AND f.ativo = 1" : "")
                + (f.isEmpty() ? "" : " AND (f.descricao LIKE ? OR f.codigo LIKE ? OR f.categoria LIKE ? OR f.grupo LIKE ? OR f.origem LIKE ?)")
                + " ORDER BY f.categoria, f.descricao")) {
            if (!f.isEmpty()) {
                ps.setString(1, "%" + f + "%");
                ps.setString(2, "%" + f + "%");
                ps.setString(3, "%" + f + "%");
                ps.setString(4, "%" + f + "%");
                ps.setString(5, "%" + f + "%");
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(lerInsumo(rs));
            }
        }
        return l;
    }

    private static Insumo lerInsumo(ResultSet rs) throws SQLException {
        Insumo i = new Insumo();
        i.id = rs.getInt("id");
        i.codigo = nv(rs.getString("codigo"));
        i.descricao = nv(rs.getString("descricao"));
        i.categoria = nv(rs.getString("categoria"));
        i.unidade = nv(rs.getString("unidade"));
        i.custoUnitario = rs.getDouble("custo_unitario");
        i.ultimoCusto = rs.getDouble("ultimo_custo");
        i.dataUltimoCusto = rs.getTimestamp("data_ultimo_custo");
        i.maiorCusto = rs.getDouble("maior_custo");
        i.custoDigitado = rs.getDouble("custo_digitado");
        i.obsCusto = nv(rs.getString("obs_custo"));
        i.estoque = rs.getDouble("estoque");
        i.estoqueMinimo = rs.getDouble("estoque_minimo");
        i.fornecedor = nv(rs.getString("fornecedor"));
        i.ativo = rs.getInt("ativo") == 1;
        int cp = rs.getInt("controle_produto");
        i.controleProduto = rs.wasNull() ? null : cp;
        i.fatorNota = rs.getDouble("fator_nota") > 0 ? rs.getDouble("fator_nota") : 1;
        i.origem = nv(rs.getString("origem"));
        i.grupo = nv(rs.getString("grupo"));
        i.perfil = nv(rs.getString("perfil"));
        i.validade = rs.getDate("validade");
        try { i.descricaoProdutoSistema = nv(rs.getString("desc_sistema")); } catch (SQLException semJoin) { }
        return i;
    }

    /** Inclui (id = 0) ou altera os dados cadastrais. O estoque só muda por movimento. */
    public int salvarInsumo(Insumo i) throws SQLException {
        if (i.descricao == null || i.descricao.trim().isEmpty()) throw new SQLException("Informe a descrição do insumo.");
        try (Connection c = conexao()) {
            if (i.id == 0) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_insumo (codigo, descricao, categoria, unidade,"
                        + " custo_unitario, estoque_minimo, fornecedor, ativo, controle_produto, fator_nota, origem, grupo, perfil, validade, custo_digitado, obs_custo, ultimo_custo)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    preencherInsumo(ps, i);
                    ps.setDouble(17, i.custoUnitario);   // último preço começa igual ao custo informado
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); i.id = rs.getInt(1); }
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET codigo=?, descricao=?, categoria=?,"
                        + " unidade=?, custo_unitario=?, estoque_minimo=?, fornecedor=?, ativo=?, controle_produto=?, fator_nota=?, origem=?, grupo=?, perfil=?, validade=?, custo_digitado=?, obs_custo=? WHERE id=?")) {
                    preencherInsumo(ps, i);
                    ps.setInt(17, i.id);
                    ps.executeUpdate();
                }
            }
        }
        return i.id;
    }

    private static void preencherInsumo(PreparedStatement ps, Insumo i) throws SQLException {
        ps.setString(1, i.codigo.trim());
        ps.setString(2, i.descricao.trim().toUpperCase());
        ps.setString(3, i.categoria);
        ps.setString(4, i.unidade.trim().toUpperCase());
        ps.setDouble(5, i.custoUnitario);
        ps.setDouble(6, i.estoqueMinimo);
        ps.setString(7, i.fornecedor.trim());
        ps.setInt(8, i.ativo ? 1 : 0);
        if (i.controleProduto == null) ps.setNull(9, java.sql.Types.INTEGER); else ps.setInt(9, i.controleProduto);
        ps.setDouble(10, i.fatorNota > 0 ? i.fatorNota : 1);
        ps.setString(11, corta(i.origem.trim(), 40));
        ps.setString(12, corta(i.grupo.trim(), 60));
        ps.setString(13, corta(i.perfil.trim(), 250));
        if (i.validade == null) ps.setNull(14, java.sql.Types.DATE); else ps.setDate(14, new java.sql.Date(i.validade.getTime()));
        ps.setDouble(15, Math.max(0, i.custoDigitado));
        ps.setString(16, corta(i.obsCusto, 200));
    }

    /**
     * Movimento manual do estoque de insumo: ENTRADA (compra, atualiza o custo médio), AJUSTE (+/-)
     * ou INVENTARIO (quantidade = contagem).
     */
    public double movimentarInsumo(int insumoId, String tipo, double quantidade, double custoUnitario,
                                   String documento, String usuario, String obs) throws SQLException {
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Insumo i = travarInsumo(c, insumoId);
                double delta;
                if ("INVENTARIO".equals(tipo)) delta = arred3(quantidade - i.estoque);
                else if ("ENTRADA".equals(tipo)) {
                    if (quantidade <= 0) throw new SQLException("Quantidade da entrada deve ser maior que zero.");
                    delta = quantidade;
                } else delta = quantidade;
                double novo = arred3(i.estoque + delta);
                double custo = i.custoUnitario;
                if ("ENTRADA".equals(tipo) && custoUnitario > 0) {
                    double base = Math.max(i.estoque, 0);
                    custo = base + quantidade > 0
                            ? (base * i.custoUnitario + quantidade * custoUnitario) / (base + quantidade) : custoUnitario;
                }
                boolean compra = "ENTRADA".equals(tipo) && custoUnitario > 0;
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET estoque = ?, custo_unitario = ?,"
                        + " ultimo_custo = IF(?, ?, ultimo_custo), data_ultimo_custo = IF(?, NOW(), data_ultimo_custo) WHERE id = ?")) {
                    ps.setDouble(1, novo);
                    ps.setDouble(2, round(custo, 4));
                    ps.setBoolean(3, compra);
                    ps.setDouble(4, round(custoUnitario, 4));
                    ps.setBoolean(5, compra);
                    ps.setInt(6, insumoId);
                    ps.executeUpdate();
                }
                movimentoInsumo(c, insumoId, tipo, delta, "ENTRADA".equals(tipo) ? custoUnitario : i.custoUnitario,
                        i.estoque, novo, documento, null, usuario, obs);
                if (compra) registrarCompra(c, insumoId, i.fornecedor, "", documento, quantidade, custoUnitario, "ENTRADA", usuario);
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

    /** Registra a compra do insumo (fornecedor, documento, preço) e atualiza o maior preço já pago. */
    static void registrarCompra(Connection c, int insumoId, String fornecedor, String cnpj, String documento, double qtd,
                                double custo, String origem, String usuario) throws SQLException {
        if (custo <= 0) return;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_insumo_compra (insumo_id, data_hora, fornecedor, cnpj,"
                + " documento, quantidade, custo_unitario, origem, usuario) VALUES (?,?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, insumoId);
            ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
            ps.setString(3, corta(nv(fornecedor).trim().toUpperCase(), 120));
            ps.setString(4, corta(nv(cnpj).replaceAll("[^0-9]", ""), 14));
            ps.setString(5, corta(documento, 80));
            ps.setDouble(6, qtd);
            ps.setDouble(7, round(custo, 4));
            ps.setString(8, origem);
            ps.setString(9, corta(usuario, 60));
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET maior_custo = GREATEST(maior_custo, ?) WHERE id = ?")) {
            ps.setDouble(1, round(custo, 4));
            ps.setInt(2, insumoId);
            ps.executeUpdate();
        }
    }

    /** Fornecedores do insumo: {fornecedor, CNPJ, compras, última compra, último preço, menor preço, maior preço, preço médio}. */
    public List<Object[]> fornecedoresDoInsumo(int insumoId) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT COALESCE(NULLIF(fornecedor,''),'(sem fornecedor)'),"
                + " MAX(cnpj), COUNT(*), MAX(data_hora), MIN(custo_unitario), MAX(custo_unitario),"
                + " SUM(quantidade * custo_unitario) / NULLIF(SUM(quantidade),0),"
                + " SUBSTRING_INDEX(GROUP_CONCAT(custo_unitario ORDER BY data_hora DESC, id DESC), ',', 1)"
                + " FROM fab_insumo_compra WHERE insumo_id = ? GROUP BY 1 ORDER BY MAX(data_hora) DESC")) {
            ps.setInt(1, insumoId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{rs.getString(1), nv(rs.getString(2)), rs.getInt(3), rs.getTimestamp(4),
                        rs.getDouble(8), rs.getDouble(5), rs.getDouble(6), rs.getDouble(7)});
            }
        }
        return l;
    }

    /** Compras do insumo: {data, fornecedor, documento, quantidade, preço, origem, usuário}. */
    public List<Object[]> comprasDoInsumo(int insumoId) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT data_hora, fornecedor, documento, quantidade,"
                + " custo_unitario, origem, usuario FROM fab_insumo_compra WHERE insumo_id = ? ORDER BY id DESC LIMIT 300")) {
            ps.setInt(1, insumoId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{rs.getTimestamp(1), nv(rs.getString(2)), nv(rs.getString(3)), rs.getDouble(4),
                        rs.getDouble(5), nv(rs.getString(6)), nv(rs.getString(7))});
            }
        }
        return l;
    }

    static Insumo travarInsumo(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM fab_insumo WHERE id = ? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Insumo " + id + " não encontrado.");
                return lerInsumo(rs);
            }
        }
    }

    static void movimentoInsumo(Connection c, int insumoId, String tipo, double qtd, double custo,
                                        double antes, double depois, String doc, Integer loteId, String usuario,
                                        String obs) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_insumo_mov (insumo_id, tipo, quantidade,"
                + " custo_unitario, saldo_anterior, saldo_posterior, documento, lote_id, usuario, obs)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            ps.setInt(1, insumoId);
            ps.setString(2, tipo);
            ps.setDouble(3, qtd);
            ps.setDouble(4, custo);
            ps.setDouble(5, antes);
            ps.setDouble(6, depois);
            ps.setString(7, corta(doc, 80));
            if (loteId == null) ps.setNull(8, java.sql.Types.INTEGER); else ps.setInt(8, loteId);
            ps.setString(9, corta(usuario, 60));
            ps.setString(10, corta(obs, 200));
            ps.executeUpdate();
        }
    }

    // =====================================================================
    // NOTAS DE ENTRADA DO SISTEMA -> ESTOQUE DE INSUMOS
    // =====================================================================
    /** Item de nota de entrada (Entrada de NF-e do NewSystem) de um produto ligado a um insumo. */
    public static class ItemNota {
        public int idNota, nItem, insumoId, controle;
        public String numero = "", fornecedor = "", descricao = "", insumo = "", unidadeInsumo = "";
        public Date dataEntrada;
        public double qtdNota, custoNota, fator = 1;

        public double qtdInsumo() { return arred3(qtdNota * fator); }

        public double custoInsumo() { return fator > 0 ? round(custoNota / fator, 4) : custoNota; }
    }

    /** Itens das notas de entrada ainda não importados, dos produtos ligados a algum insumo (mais novos primeiro). */
    public List<ItemNota> itensNotasPendentes() throws SQLException {
        List<ItemNota> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT i.ID_NOTA_ENTRADA, i.N_ITEM,"
                + " n.NUMERO, n.NOME_FORNECEDOR, n.DATA_ENTRADA, i.DESCRICAO, i.QTD_ESTOQUE, i.CUSTO_UNITARIO,"
                + " i.ID_PRODUTO, f.id, f.descricao, f.unidade, f.fator_nota"
                + " FROM notas_entrada_itens i JOIN notas_entrada n ON n.ID_NOTA_ENTRADA = i.ID_NOTA_ENTRADA"
                + " JOIN fab_insumo f ON f.controle_produto = i.ID_PRODUTO AND f.ativo = 1"
                + " LEFT JOIN fab_insumo_nota x ON x.id_nota_entrada = i.ID_NOTA_ENTRADA AND x.n_item = i.N_ITEM"
                + " WHERE x.id_nota_entrada IS NULL AND COALESCE(i.ACAO,'') <> 'IGNORAR' AND i.QTD_ESTOQUE > 0"
                + " ORDER BY n.DATA_ENTRADA DESC, i.ID_NOTA_ENTRADA DESC, i.N_ITEM LIMIT 500")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemNota it = new ItemNota();
                    it.idNota = rs.getInt(1);
                    it.nItem = rs.getInt(2);
                    it.numero = nv(rs.getString(3));
                    it.fornecedor = nv(rs.getString(4));
                    it.dataEntrada = rs.getTimestamp(5);
                    it.descricao = nv(rs.getString(6));
                    it.qtdNota = rs.getDouble(7);
                    it.custoNota = rs.getDouble(8);
                    it.controle = rs.getInt(9);
                    it.insumoId = rs.getInt(10);
                    it.insumo = nv(rs.getString(11));
                    it.unidadeInsumo = nv(rs.getString(12));
                    it.fator = rs.getDouble(13) > 0 ? rs.getDouble(13) : 1;
                    l.add(it);
                }
            }
        } catch (SQLException e) {
            // banco sem a Entrada de NF-e ainda (tabelas não criadas): nada a importar
            if (e.getMessage() != null && e.getMessage().toLowerCase().contains("notas_entrada")) return l;
            throw e;
        }
        return l;
    }

    /**
     * Importa os itens escolhidos, numa transação só: entrada no insumo (quantidade x fator, custo da nota / fator,
     * atualiza o custo médio), baixa do produto de venda (Kardex "Transferido para a Manufatura") e marca o item
     * como importado (não entra duas vezes).
     *
     * @return quantidade de itens importados
     */
    public int importarItensNota(List<ItemNota> itens, String usuario, String autorizadoPor) throws Exception {
        if (itens == null || itens.isEmpty()) return 0;
        try (Connection c = conexao()) {
            estoque.EstoqueMateriaisRepository.prepararEstrutura(c);   // DDL antes da transação
            c.setAutoCommit(false);
            try {
                estoque.EstoqueMateriaisRepository est = new estoque.EstoqueMateriaisRepository();
                int n = 0;
                for (ItemNota it : itens) {
                    try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fab_insumo_nota (id_nota_entrada,"
                            + " n_item, insumo_id, quantidade, custo_unitario, usuario) VALUES (?,?,?,?,?,?)")) {
                        ps.setInt(1, it.idNota);
                        ps.setInt(2, it.nItem);
                        ps.setInt(3, it.insumoId);
                        ps.setDouble(4, it.qtdInsumo());
                        ps.setDouble(5, it.custoInsumo());
                        ps.setString(6, corta(usuario, 60));
                        if (ps.executeUpdate() == 0) continue;   // já importado por outro computador
                    }
                    Insumo i = travarInsumo(c, it.insumoId);
                    double q = it.qtdInsumo(), custo = it.custoInsumo();
                    double base = Math.max(i.estoque, 0);
                    double medio = base + q > 0 ? (base * i.custoUnitario + q * custo) / (base + q) : custo;
                    double novo = arred3(i.estoque + q);
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET estoque = ?, custo_unitario = ?,"
                            + " ultimo_custo = ?, data_ultimo_custo = NOW() WHERE id = ?")) {
                        ps.setDouble(1, novo);
                        ps.setDouble(2, round(medio, 4));
                        ps.setDouble(3, round(custo, 4));
                        ps.setInt(4, i.id);
                        ps.executeUpdate();
                    }
                    String doc = "NF " + it.numero + " item " + it.nItem;
                    movimentoInsumo(c, i.id, "ENTRADA_NOTA", q, custo, i.estoque, novo, doc, null, usuario,
                            corta(it.fornecedor, 120));
                    registrarCompra(c, i.id, it.fornecedor, "", doc, q, custo, "NOTA_ENTRADA", usuario);
                    est.saidaParaManufatura(c, it.controle, it.qtdNota, doc + " -> insumo " + i.descricao, usuario,
                            autorizadoPor, "Item da nota passado para o estoque de insumos da Manufatura");
                    n++;
                }
                c.commit();
                return n;
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Movimentos de um insumo (ou de todos, se insumoId = 0), mais recentes primeiro. */
    public List<Object[]> movimentosInsumo(int insumoId) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT m.data_hora, i.descricao,"
                + " m.tipo, m.quantidade, m.custo_unitario, m.saldo_anterior, m.saldo_posterior, m.documento,"
                + " m.usuario, m.obs FROM fab_insumo_mov m JOIN fab_insumo i ON i.id = m.insumo_id"
                + (insumoId > 0 ? " WHERE m.insumo_id = ?" : "") + " ORDER BY m.id DESC LIMIT 500")) {
            if (insumoId > 0) ps.setInt(1, insumoId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    l.add(new Object[]{rs.getTimestamp(1), rs.getString(2), rs.getString(3), rs.getDouble(4),
                            rs.getDouble(5), rs.getDouble(6), rs.getDouble(7), nv(rs.getString(8)),
                            nv(rs.getString(9)), nv(rs.getString(10))});
                }
            }
        }
        return l;
    }

    // =====================================================================
    // PRODUTOS FABRICADOS + FÓRMULA
    // =====================================================================
    public List<Produto> produtos(boolean soAtivos) throws SQLException {
        List<Produto> l = new ArrayList<>();
        try (Connection c = conexao(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT f.*, p.descricao AS desc_venda, m.nome AS ficha_nome FROM fab_produto f"
                     + " LEFT JOIN produtos p ON p.controle = f.controle_produto LEFT JOIN fab_ficha_modelo m ON m.id = f.ficha_modelo_id"
                     + (soAtivos ? " WHERE f.ativo = 1" : "") + " ORDER BY f.descricao")) {
            while (rs.next()) l.add(lerProduto(rs));
        }
        return l;
    }

    public Produto produto(int id) throws SQLException {
        try (Connection c = conexao()) { return produto(c, id); }
    }

    static Produto produto(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT f.*, p.descricao AS desc_venda, m.nome AS ficha_nome FROM fab_produto f"
                + " LEFT JOIN produtos p ON p.controle = f.controle_produto LEFT JOIN fab_ficha_modelo m ON m.id = f.ficha_modelo_id WHERE f.id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? lerProduto(rs) : null; }
        }
    }

    private static Produto lerProduto(ResultSet rs) throws SQLException {
        Produto p = new Produto();
        p.id = rs.getInt("id");
        p.codigo = nv(rs.getString("codigo"));
        p.descricao = nv(rs.getString("descricao"));
        p.estilo = nv(rs.getString("estilo"));
        p.volumeLote = rs.getDouble("volume_lote");
        p.litrosPorUnidade = rs.getDouble("litros_por_unidade");
        p.rendimentoPct = rs.getDouble("rendimento_pct");
        p.horasHomemLote = rs.getDouble("horas_homem_lote");
        p.kwhLote = rs.getDouble("kwh_lote");
        p.diasFermentacao = rs.getInt("dias_fermentacao");
        p.diasMaturacao = rs.getInt("dias_maturacao");
        p.diasQuarentena = rs.getInt("dias_quarentena");
        p.diasValidade = rs.getInt("dias_validade");
        p.sigla = nv(rs.getString("sigla"));
        int fm = rs.getInt("ficha_modelo_id");
        p.fichaModeloId = rs.wasNull() || fm <= 0 ? null : fm;
        p.horasBrassagem = rs.getDouble("horas_brassagem");
        p.horasResfriamento = rs.getDouble("horas_resfriamento");
        try { p.fichaModeloNome = nv(rs.getString("ficha_nome")); } catch (SQLException semJoin) { }
        int cp = rs.getInt("controle_produto");
        p.controleProduto = rs.wasNull() ? null : cp;
        p.descricaoProdutoVenda = nv(rs.getString("desc_venda"));
        p.obs = nv(rs.getString("obs"));
        p.ativo = rs.getInt("ativo") == 1;
        return p;
    }

    public int salvarProduto(Produto p) throws SQLException {
        try (Connection c = conexao()) { return salvarProduto(c, p); }
    }

    static int salvarProduto(Connection c, Produto p) throws SQLException {
        if (p.descricao == null || p.descricao.trim().isEmpty()) throw new SQLException("Informe a descrição do produto.");
        if (p.volumeLote <= 0) throw new SQLException("O volume do lote deve ser maior que zero.");
        if (p.litrosPorUnidade <= 0) throw new SQLException("Litros por unidade deve ser maior que zero.");
        {
            String campos = "codigo=?, descricao=?, estilo=?, volume_lote=?, litros_por_unidade=?, rendimento_pct=?,"
                    + " horas_homem_lote=?, kwh_lote=?, dias_fermentacao=?, dias_maturacao=?, dias_quarentena=?,"
                    + " controle_produto=?, obs=?, ativo=?, dias_validade=?, sigla=?, ficha_modelo_id=?, horas_brassagem=?, horas_resfriamento=?";
            String sql = p.id == 0 ? "INSERT INTO fab_produto SET " + campos : "UPDATE fab_produto SET " + campos + " WHERE id=?";
            try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, p.codigo.trim());
                ps.setString(2, p.descricao.trim().toUpperCase());
                ps.setString(3, p.estilo.trim());
                ps.setDouble(4, p.volumeLote);
                ps.setDouble(5, p.litrosPorUnidade);
                ps.setDouble(6, p.rendimentoPct);
                ps.setDouble(7, p.horasHomemLote);
                ps.setDouble(8, p.kwhLote);
                ps.setInt(9, p.diasFermentacao);
                ps.setInt(10, p.diasMaturacao);
                ps.setInt(11, p.diasQuarentena);
                if (p.controleProduto == null) ps.setNull(12, java.sql.Types.INTEGER); else ps.setInt(12, p.controleProduto);
                ps.setString(13, corta(p.obs, 500));
                ps.setInt(14, p.ativo ? 1 : 0);
                ps.setInt(15, Math.max(0, p.diasValidade));
                ps.setString(16, corta(p.sigla == null ? "" : p.sigla.trim().toUpperCase().replaceAll("[^A-Z0-9]", ""), 8));
                if (p.fichaModeloId == null) ps.setNull(17, java.sql.Types.INTEGER); else ps.setInt(17, p.fichaModeloId);
                ps.setDouble(18, Math.max(0, p.horasBrassagem));
                ps.setDouble(19, Math.max(0, p.horasResfriamento));
                if (p.id != 0) ps.setInt(20, p.id);
                ps.executeUpdate();
                if (p.id == 0) try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); p.id = rs.getInt(1); }
            }
        }
        return p.id;
    }

    public List<ItemFormula> formula(int produtoId) throws SQLException {
        try (Connection c = conexao()) { return formula(c, produtoId, baseDoProduto(c, produto(c, produtoId))); }
    }

    /** true quando o parâmetro base_custo_insumo = 1 (último preço de compra). */
    static boolean usarUltimoPreco(Connection c) throws SQLException { return baseCusto(c) == BASE_ULTIMO; }

    /** Base do produto: a do modelo de ficha dele (se tiver e for ativo), senão a dos Custos Indiretos. */
    static int baseDoProduto(Connection c, Produto p) throws SQLException {
        FichaModeloRepository.Modelo m = p == null ? null : FichaModeloRepository.ativo(c, p.fichaModeloId);
        return m != null && m.base >= 0 && m.base <= 3 ? m.base : baseCusto(c);
    }

    /** Base padrão do custo dos insumos (Custos Indiretos): 0 médio, 1 último, 2 maior, 3 digitado. */
    static int baseCusto(Connection c) throws SQLException {
        int b = (int) Math.round(parametro(c, P_BASE_CUSTO));
        return b < 0 || b > 3 ? BASE_MEDIO : b;
    }

    /** Fórmula com o custo de cada insumo pela base escolhida (último preço ou médio; sem último preço usa o médio). */
    private static List<ItemFormula> formula(Connection c, int produtoId, int base) throws SQLException {
        List<ItemFormula> l = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT f.id, f.insumo_id, f.quantidade, f.etapa, i.descricao,"
                + " i.unidade, i.categoria, i.custo_unitario, i.ultimo_custo, i.maior_custo, i.custo_digitado FROM fab_formula_item f JOIN fab_insumo i ON i.id = f.insumo_id"
                + " WHERE f.produto_id = ? ORDER BY FIELD(f.etapa,'BRASSAGEM','FERVURA','FERMENTACAO','MATURACAO','ENVASE'),"
                + " i.categoria, i.descricao")) {
            ps.setInt(1, produtoId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemFormula it = new ItemFormula();
                    it.id = rs.getInt(1);
                    it.insumoId = rs.getInt(2);
                    it.quantidade = rs.getDouble(3);
                    it.etapa = nv(rs.getString(4));
                    it.insumo = nv(rs.getString(5));
                    it.unidade = nv(rs.getString(6));
                    it.categoria = nv(rs.getString(7));
                    it.custoMedio = rs.getDouble(8);
                    it.ultimoCusto = rs.getDouble(9);
                    it.maiorCusto = rs.getDouble(10);
                    it.custoDigitado = rs.getDouble(11);
                    it.custoUnitario = base == BASE_ULTIMO && it.ultimoCusto > 0 ? it.ultimoCusto
                            : base == BASE_MAIOR && it.maiorCusto > 0 ? it.maiorCusto
                            : base == BASE_DIGITADO && it.custoDigitado > 0 ? it.custoDigitado : it.custoMedio;
                    l.add(it);
                }
            }
        }
        return l;
    }

    public void adicionarItemFormula(int produtoId, int insumoId, double quantidade, String etapa) throws SQLException {
        if (quantidade <= 0) throw new SQLException("Quantidade deve ser maior que zero.");
        try (Connection c = conexao()) { inserirItemFormula(c, produtoId, insumoId, quantidade, etapa); }
    }

    public void alterarItemFormula(int itemId, double quantidade, String etapa) throws SQLException {
        if (quantidade <= 0) throw new SQLException("Quantidade deve ser maior que zero.");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE fab_formula_item SET quantidade = ?, etapa = ? WHERE id = ?")) {
            ps.setDouble(1, quantidade);
            ps.setString(2, etapa);
            ps.setInt(3, itemId);
            ps.executeUpdate();
        }
    }

    public void excluirItemFormula(int itemId) throws SQLException {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("DELETE FROM fab_formula_item WHERE id = ?")) {
            ps.setInt(1, itemId);
            ps.executeUpdate();
        }
    }

    /**
     * Cria outra fórmula a partir de um produto (ex.: CERVEJA PILSEN -> CERVEJA PILSEN - LÚPULO GALAXY): copia os dados
     * do produto e todos os itens da fórmula. Devolve o id do novo produto.
     */
    public int duplicarProduto(int produtoId, String novaDescricao, String novoCodigo) throws SQLException {
        if (novaDescricao == null || novaDescricao.trim().isEmpty()) throw new SQLException("Informe a descrição da nova fórmula.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Produto p = produto(c, produtoId);
                if (p == null) throw new SQLException("Produto não encontrado.");
                List<ItemFormula> itens = formula(c, produtoId, BASE_MEDIO);
                p.id = 0;
                p.descricao = novaDescricao;
                p.codigo = novoCodigo == null ? "" : novoCodigo;
                p.controleProduto = null;   // a nova cerveja costuma ser outro produto de venda
                p.obs = "Fórmula criada a partir de " + produto(c, produtoId).descricao + ". " + p.obs;
                int novo = salvarProduto(c, p);
                for (ItemFormula it : itens) inserirItemFormula(c, novo, it.insumoId, it.quantidade, it.etapa);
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

    // =====================================================================
    // FICHA DE CUSTO
    // =====================================================================
    /**
     * Ficha de custo de um lote do produto com o volume informado (0 = volume padrão do produto).
     * Insumos: quantidade da fórmula proporcional ao volume x custo médio atual.
     * Mão de obra: horas homem do lote x valor da hora. Energia: kWh do lote x valor do kWh.
     * Aluguel e despesas fixas: (valor mensal / produção mensal em litros) x litros produzidos.
     */
    public FichaCusto fichaCusto(int produtoId, double volume) throws SQLException {
        return fichaCusto(produtoId, volume, null);
    }

    /** @param ultimoPreco true = último preço de compra, false = custo médio, null = o padrão dos Custos Indiretos. */
    public FichaCusto fichaCusto(int produtoId, double volume, Boolean ultimoPreco) throws SQLException {
        return fichaCustoBase(produtoId, volume, ultimoPreco == null ? null : (ultimoPreco ? BASE_ULTIMO : BASE_MEDIO));
    }

    /** @param base BASE_MEDIO, BASE_ULTIMO, BASE_MAIOR, BASE_DIGITADO ou null = o padrão dos Custos Indiretos. */
    public FichaCusto fichaCustoBase(int produtoId, double volume, Integer base) throws SQLException {
        try (Connection c = conexao()) {
            Produto p = produto(c, produtoId);
            int ult = base == null ? baseDoProduto(c, p) : base;
            if (p == null) throw new SQLException("Produto " + produtoId + " não encontrado.");
            double vol = volume > 0 ? volume : p.volumeLote;
            double fator = vol / p.volumeLote;
            FichaCusto f = montarFicha(c, p, vol, formulaEscalada(formula(c, produtoId, ult), fator),
                    p.horasHomemLote * fator, p.kwhLote * fator, vol * p.rendimentoPct / 100.0);
            f.base = ult;
            f.ultimoPreco = ult == BASE_ULTIMO;
            return f;
        }
    }

    private static List<ItemFormula> formulaEscalada(List<ItemFormula> f, double fator) {
        for (ItemFormula it : f) it.quantidade = round(it.quantidade * fator, 4);
        return f;
    }

    private static FichaCusto montarFicha(Connection c, Produto p, double volume, List<ItemFormula> itens,
                                          double horas, double kwh, double litros) throws SQLException {
        FichaCusto f = new FichaCusto();
        f.produto = p;
        f.volumeLote = volume;
        f.litrosProduzidos = arred3(litros);
        f.unidades = p.litrosPorUnidade > 0 ? arred3(litros / p.litrosPorUnidade) : 0;

        for (ItemFormula it : itens) {
            LinhaCusto l = new LinhaCusto("INSUMOS", it.insumo + "  [" + it.etapa + "]", it.unidade,
                    it.quantidade, it.custoUnitario);
            f.linhas.add(l);
            f.insumos += l.total;
        }
        FichaModeloRepository.Modelo mod = FichaModeloRepository.ativo(c, p.fichaModeloId);
        f.modelo = mod == null ? "" : mod.nome;
        double vh = mod != null ? mod.horaHomem : parametro(c, P_HORA_HOMEM), vk = mod != null ? mod.kwh : parametro(c, P_KWH);
        double prodMensal = mod != null ? mod.producaoMensal : parametro(c, P_PRODUCAO_MENSAL);
        double aluguelLitro = prodMensal > 0 ? (mod != null ? mod.aluguel : parametro(c, P_ALUGUEL)) / prodMensal : 0;
        double fixosLitro = prodMensal > 0 ? (mod != null ? mod.fixos : parametro(c, P_FIXOS)) / prodMensal : 0;

        LinhaCusto mo = new LinhaCusto("MÃO DE OBRA", "Hora homem", "H", round(horas, 2), vh);
        LinhaCusto en = new LinhaCusto("ENERGIA ELÉTRICA", "Consumo do lote", "KWH", round(kwh, 2), vk);
        LinhaCusto al = new LinhaCusto("ALUGUEL", "Rateio por litro produzido", "L", f.litrosProduzidos, round(aluguelLitro, 4));
        LinhaCusto fx = new LinhaCusto("DESPESAS FIXAS", "Água, gás, limpeza, contador (rateio por litro)", "L",
                f.litrosProduzidos, round(fixosLitro, 4));
        f.linhas.add(mo);
        f.linhas.add(en);
        f.linhas.add(al);
        f.linhas.add(fx);
        f.maoDeObra = mo.total;
        f.energia = en.total;
        f.aluguel = al.total;
        f.fixos = fx.total;
        f.insumos = arred2(f.insumos);
        f.total = arred2(f.insumos + f.maoDeObra + f.energia + f.aluguel + f.fixos);
        for (LinhaCusto l : f.linhas) l.pct = f.total > 0 ? round(l.total * 100.0 / f.total, 2) : 0;
        f.custoLitro = f.litrosProduzidos > 0 ? round(f.total / f.litrosProduzidos, 4) : 0;
        f.custoUnidade = f.unidades > 0 ? round(f.total / f.unidades, 4) : 0;
        f.margemPct = mod != null ? mod.margem : parametro(c, P_MARGEM);
        f.precoSugeridoLitro = arred2(f.custoLitro * (1 + f.margemPct / 100.0));
        f.precoSugeridoUnidade = arred2(f.custoUnidade * (1 + f.margemPct / 100.0));
        return f;
    }

    // =====================================================================
    // LOTES
    // =====================================================================
    public List<Lote> lotes(String status) throws SQLException {
        List<Lote> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT l.*, f.descricao AS produto"
                + " FROM fab_lote l JOIN fab_produto f ON f.id = l.produto_id"
                + (status == null ? "" : " WHERE l.status = ?") + " ORDER BY l.id DESC LIMIT 500")) {
            if (status != null) ps.setString(1, status);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(lerLote(rs));
            }
        }
        return l;
    }

    public Lote lote(int id) throws SQLException {
        try (Connection c = conexao()) { return lote(c, id, false); }
    }

    static Lote lote(Connection c, int id, boolean travar) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT l.*, f.descricao AS produto FROM fab_lote l"
                + " JOIN fab_produto f ON f.id = l.produto_id WHERE l.id = ?" + (travar ? " FOR UPDATE" : ""))) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? lerLote(rs) : null; }
        }
    }

    private static Lote lerLote(ResultSet rs) throws SQLException {
        Lote l = new Lote();
        l.id = rs.getInt("id");
        l.numero = nv(rs.getString("numero"));
        l.produtoId = rs.getInt("produto_id");
        l.produto = nv(rs.getString("produto"));
        l.status = nv(rs.getString("status"));
        l.dataInicio = rs.getTimestamp("data_inicio");
        l.dataQuarentena = rs.getTimestamp("data_quarentena");
        l.liberacaoPrevista = rs.getDate("liberacao_prevista");
        l.dataLiberacao = rs.getTimestamp("data_liberacao");
        l.dataValidade = rs.getDate("data_validade");
        l.litrosDescartados = rs.getDouble("litros_descartados");
        l.volumePrevisto = rs.getDouble("volume_previsto");
        l.volumeReal = rs.getDouble("volume_real");
        l.horasHomem = rs.getDouble("horas_homem");
        l.kwh = rs.getDouble("kwh");
        l.unidades = rs.getDouble("unidades");
        l.custoInsumos = rs.getDouble("custo_insumos");
        l.custoMaoObra = rs.getDouble("custo_mao_obra");
        l.custoEnergia = rs.getDouble("custo_energia");
        l.custoRateio = rs.getDouble("custo_rateio");
        l.custoTotal = rs.getDouble("custo_total");
        l.custoLitro = rs.getDouble("custo_litro");
        l.usuario = nv(rs.getString("usuario"));
        l.liberadoPor = nv(rs.getString("liberado_por"));
        l.motivoReprovacao = nv(rs.getString("motivo_reprovacao"));
        l.documentoEstoque = nv(rs.getString("documento_estoque"));
        l.obs = nv(rs.getString("obs"));
        return l;
    }

    /** Insumos consumidos pelo lote: {insumo, unidade, quantidade, custo unitário, total}. */
    public List<Object[]> insumosDoLote(int loteId) throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT i.descricao, i.unidade,"
                + " li.quantidade, li.custo_unitario FROM fab_lote_insumo li JOIN fab_insumo i ON i.id = li.insumo_id"
                + " WHERE li.lote_id = ? ORDER BY i.categoria, i.descricao")) {
            ps.setInt(1, loteId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(new Object[]{rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                        arred2(rs.getDouble(3) * rs.getDouble(4))});
            }
        }
        return l;
    }

    /**
     * Abre o lote (status PRODUCAO) e dá baixa nos insumos da fórmula, proporcional ao volume.
     * Se faltar insumo e permitirNegativo = false, recusa e diz o que falta.
     */
    public Lote criarLote(int produtoId, double volume, String usuario, String obs, boolean permitirNegativo)
            throws SQLException {
        return criarLote(produtoId, volume, null, usuario, obs, permitirNegativo);
    }

    /** @param numeroInformado número do lote digitado (null ou vazio = gera pelo formato dos Custos Indiretos). */
    public Lote criarLote(int produtoId, double volume, String numeroInformado, String usuario, String obs, boolean permitirNegativo)
            throws SQLException {
        if (volume <= 0) throw new SQLException("Volume do lote deve ser maior que zero.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Produto p = produto(c, produtoId);
                if (p == null) throw new SQLException("Produto não encontrado.");
                int ult = baseDoProduto(c, p);
                List<ItemFormula> itens = formulaEscalada(formula(c, produtoId, ult), volume / p.volumeLote);
                if (itens.isEmpty()) throw new SQLException("O produto " + p.descricao + " não tem fórmula (insumos).");

                StringBuilder falta = new StringBuilder();
                Map<Integer, Insumo> travados = new LinkedHashMap<>();
                for (ItemFormula it : itens) {
                    Insumo i = travarInsumo(c, it.insumoId);
                    travados.put(it.insumoId, i);
                    if (i.estoque < it.quantidade) falta.append("\n - ").append(i.descricao).append(": precisa ")
                            .append(fmt(it.quantidade)).append(" ").append(i.unidade).append(", tem ").append(fmt(i.estoque));
                }
                if (falta.length() > 0 && !permitirNegativo) throw new FaltaInsumoException(falta.toString());

                String numero = numeroInformado == null || numeroInformado.trim().isEmpty() ? proximoNumero(c, p)
                        : corta(numeroInformado.trim().toUpperCase(), 20);
                try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM fab_lote WHERE numero = ?")) {
                    ps.setString(1, numero);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) throw new SQLException("Já existe o lote " + numero + "."); }
                }
                int loteId;
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_lote (numero, produto_id, status,"
                        + " data_inicio, volume_previsto, usuario, obs) VALUES (?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, numero);
                    ps.setInt(2, produtoId);
                    ps.setString(3, PRODUCAO);
                    ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
                    ps.setDouble(5, volume);
                    ps.setString(6, corta(usuario, 60));
                    ps.setString(7, corta(obs, 500));
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) { rs.next(); loteId = rs.getInt(1); }
                }
                for (ItemFormula it : itens) {
                    Insumo i = travados.get(it.insumoId);
                    double novo = arred3(i.estoque - it.quantidade);
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET estoque = ? WHERE id = ?")) {
                        ps.setDouble(1, novo);
                        ps.setInt(2, i.id);
                        ps.executeUpdate();
                    }
                    movimentoInsumo(c, i.id, "CONSUMO_LOTE", -it.quantidade, i.custo(ult), i.estoque, novo,
                            "LOTE " + numero, loteId, usuario, it.etapa);
                    i.estoque = novo;   // mesmo insumo em duas etapas
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_lote_insumo (lote_id, insumo_id,"
                            + " quantidade, custo_unitario) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE"
                            + " quantidade = quantidade + VALUES(quantidade)")) {
                        ps.setInt(1, loteId);
                        ps.setInt(2, i.id);
                        ps.setDouble(3, it.quantidade);
                        ps.setDouble(4, i.custo(ult));
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return lote(c, loteId, false);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Erro de insumo insuficiente (a tela pergunta se quer produzir mesmo assim). */
    public static class FaltaInsumoException extends SQLException {
        public FaltaInsumoException(String lista) { super("Estoque de insumos insuficiente:" + lista); }
    }

    /** Sugestão do número do próximo lote do produto (a tela mostra e deixa alterar). */
    public String sugerirNumeroLote(int produtoId) throws SQLException {
        try (Connection c = conexao()) { return proximoNumero(c, produto(c, produtoId)); }
    }

    /** Sigla do produto; sem sigla, as 3 primeiras letras da descrição sem a palavra CERVEJA. */
    static String sigla(Produto p) {
        if (p != null && !p.sigla.isEmpty()) return p.sigla;
        String d = p == null ? "" : p.descricao.toUpperCase().replace("CERVEJA", "").replaceAll("[^A-Z0-9]", "");
        return d.isEmpty() ? "LOT" : d.substring(0, Math.min(3, d.length()));
    }

    private static String proximoNumero(Connection c, Produto p) throws SQLException {
        int formato = (int) Math.round(parametro(c, P_FORMATO_LOTE));
        Date hoje = new Date();
        String prefixo;
        int digitos;
        if (formato == 1) {
            prefixo = sigla(p) + "-" + new SimpleDateFormat("yyMMdd").format(hoje) + "-";
            digitos = 2;
        } else if (formato == 2) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            prefixo = new SimpleDateFormat("yy").format(hoje) + String.format("%03d", cal.get(java.util.Calendar.DAY_OF_YEAR)) + "-";
            digitos = 2;
        } else {
            return proximoNumero(c);
        }
        int n = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT numero FROM fab_lote WHERE numero LIKE ?")) {
            ps.setString(1, prefixo + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try { n = Math.max(n, Integer.parseInt(rs.getString(1).substring(prefixo.length()))); } catch (Exception ignore) { }
                }
            }
        }
        return prefixo + String.format("%0" + digitos + "d", n + 1);
    }

    private static String proximoNumero(Connection c) throws SQLException {
        String prefixo = "L" + new SimpleDateFormat("yyyy").format(new Date()) + "-";
        int n = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT numero FROM fab_lote WHERE numero LIKE ?"
                + " ORDER BY id DESC LIMIT 1 FOR UPDATE")) {
            ps.setString(1, prefixo + "%");
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    try { n = Integer.parseInt(rs.getString(1).substring(prefixo.length())); } catch (Exception ignore) { }
                }
            }
        }
        return prefixo + String.format("%04d", n + 1);
    }

    /**
     * Fim da produção: informa o volume real envasado, as horas homem e o kWh gastos; calcula o custo real
     * do lote e manda para a QUARENTENA (liberação prevista = hoje + dias de quarentena do produto).
     */
    public Lote enviarQuarentena(int loteId, double volumeReal, double horas, double kwh, String usuario)
            throws SQLException {
        if (volumeReal <= 0) throw new SQLException("Volume real deve ser maior que zero.");
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                Lote l = lote(c, loteId, true);
                if (l == null) throw new SQLException("Lote não encontrado.");
                if (!PRODUCAO.equals(l.status)) throw new SQLException("O lote " + l.numero + " não está em produção.");
                Produto p = produto(c, l.produtoId);
                List<ItemFormula> itens = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT li.insumo_id, li.quantidade, li.custo_unitario,"
                        + " i.descricao, i.unidade FROM fab_lote_insumo li JOIN fab_insumo i ON i.id = li.insumo_id"
                        + " WHERE li.lote_id = ?")) {
                    ps.setInt(1, loteId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            ItemFormula it = new ItemFormula();
                            it.insumoId = rs.getInt(1);
                            it.quantidade = rs.getDouble(2);
                            it.custoUnitario = rs.getDouble(3);
                            it.insumo = rs.getString(4);
                            it.unidade = rs.getString(5);
                            it.etapa = "LOTE";
                            itens.add(it);
                        }
                    }
                }
                FichaCusto f = montarFicha(c, p, l.volumePrevisto, itens, horas, kwh, volumeReal);
                Date previsto = new Date(System.currentTimeMillis() + p.diasQuarentena * 86400000L);
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET status=?, volume_real=?, horas_homem=?,"
                        + " kwh=?, unidades=?, data_quarentena=?, liberacao_prevista=?, custo_insumos=?, custo_mao_obra=?,"
                        + " custo_energia=?, custo_rateio=?, custo_total=?, custo_litro=?, data_validade=? WHERE id=?")) {
                    ps.setString(1, QUARENTENA);
                    ps.setDouble(2, volumeReal);
                    ps.setDouble(3, horas);
                    ps.setDouble(4, kwh);
                    ps.setDouble(5, f.unidades);
                    ps.setTimestamp(6, new Timestamp(System.currentTimeMillis()));
                    ps.setDate(7, new java.sql.Date(previsto.getTime()));
                    ps.setDouble(8, f.insumos);
                    ps.setDouble(9, f.maoDeObra);
                    ps.setDouble(10, f.energia);
                    ps.setDouble(11, arred2(f.aluguel + f.fixos));
                    ps.setDouble(12, f.total);
                    ps.setDouble(13, f.custoLitro);
                    if (p.diasValidade > 0) ps.setDate(14, new java.sql.Date(System.currentTimeMillis() + p.diasValidade * 86400000L));
                    else ps.setNull(14, java.sql.Types.DATE);
                    ps.setInt(15, loteId);
                    ps.executeUpdate();
                }
                FabricaRepository.liberarDoLote(c, loteId, usuario, "Lote " + l.numero + " foi para a quarentena");
                c.commit();
                return lote(c, loteId, false);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Libera o lote da quarentena. Se o produto fabricado está ligado a um produto de venda, as unidades
     * entram no estoque dele (ficha Kardex ENTRADA_PRODUCAO), na mesma transação.
     */
    public Lote liberarLote(int loteId, String usuario, String autorizadoPor, String obs) throws Exception {
        return liberarLote(loteId, null, usuario, autorizadoPor, obs);
    }

    /**
     * @param controleVenda produto de venda do NewSystem que recebe as unidades deste lote (null = o ligado à fórmula;
     *                      0 = não dar entrada no estoque). Várias fórmulas podem entrar no mesmo produto (ex.: 154880 CHOPP PILSEN).
     */
    public Lote liberarLote(int loteId, Integer controleVenda, String usuario, String autorizadoPor, String obs) throws Exception {
        try (Connection c = conexao()) {
            estoque.EstoqueMateriaisRepository.prepararEstrutura(c);   // DDL antes da transação
            c.setAutoCommit(false);
            try {
                Lote l = lote(c, loteId, true);
                if (l == null) throw new SQLException("Lote não encontrado.");
                if (!QUARENTENA.equals(l.status)) throw new SQLException("O lote " + l.numero + " não está em quarentena.");
                Produto p = produto(c, l.produtoId);
                Integer destino = controleVenda == null ? p.controleProduto : (controleVenda > 0 ? controleVenda : null);
                String doc = null;
                if (destino != null && l.unidades > 0) {
                    doc = "LOTE " + l.numero + " -> " + destino;
                    new estoque.EstoqueMateriaisRepository().entradaProducao(c, destino, l.unidades,
                            doc + " - " + fmt(l.volumeReal) + " L", usuario, autorizadoPor,
                            "Lote da Manufatura liberado da quarentena (custo " + fmt(l.custoLitro) + " por litro)");
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET status=?, data_liberacao=?,"
                        + " liberado_por=?, documento_estoque=?, obs=CONCAT(COALESCE(obs,''), ?) WHERE id=?")) {
                    ps.setString(1, LIBERADO);
                    ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
                    ps.setString(3, corta(autorizadoPor, 60));
                    ps.setString(4, doc);
                    ps.setString(5, obs == null || obs.trim().isEmpty() ? "" : " | Liberação: " + obs.trim());
                    ps.setInt(6, loteId);
                    ps.executeUpdate();
                }
                c.commit();
                return lote(c, loteId, false);
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /** Reprova o lote (em produção ou quarentena): nada entra no estoque; os insumos já consumidos viram perda. */
    public void reprovarLote(int loteId, String motivo, String autorizadoPor) throws SQLException {
        if (motivo == null || motivo.trim().isEmpty()) throw new SQLException("Informe o motivo da reprovação.");
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("UPDATE fab_lote SET status=?,"
                + " motivo_reprovacao=?, liberado_por=?, data_liberacao=? WHERE id=? AND status IN (?,?)")) {
            ps.setString(1, REPROVADO);
            ps.setString(2, corta(motivo.trim(), 300));
            ps.setString(3, corta(autorizadoPor, 60));
            ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
            ps.setInt(5, loteId);
            ps.setString(6, PRODUCAO);
            ps.setString(7, QUARENTENA);
            if (ps.executeUpdate() == 0) throw new SQLException("O lote não está em produção nem em quarentena.");
            FabricaRepository.liberarDoLote(c, loteId, autorizadoPor, "Lote reprovado: " + corta(motivo.trim(), 150));
        }
    }

    /** Resumo para o painel: {em produção, em quarentena, liberados no mês, insumos abaixo do mínimo}. */
    public int[] resumo() throws SQLException {
        int[] r = new int[4];
        try (Connection c = conexao(); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT status, COUNT(*) FROM fab_lote WHERE status IN ('PRODUCAO','QUARENTENA')"
                    + " GROUP BY status")) {
                while (rs.next()) {
                    if (PRODUCAO.equals(rs.getString(1))) r[0] = rs.getInt(2); else r[1] = rs.getInt(2);
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM fab_lote WHERE status = 'LIBERADO'"
                    + " AND data_liberacao >= DATE_FORMAT(CURDATE(), '%Y-%m-01')")) {
                if (rs.next()) r[2] = rs.getInt(1);
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM fab_insumo WHERE ativo = 1 AND estoque_minimo > 0"
                    + " AND estoque < estoque_minimo")) {
                if (rs.next()) r[3] = rs.getInt(1);
            }
        }
        return r;
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) { return s == null ? null : (s.length() > max ? s.substring(0, max) : s); }

    static double round(double v, int casas) {
        return new java.math.BigDecimal(Double.toString(v)).setScale(casas, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    static double arred2(double v) { return round(v, 2); }

    static double arred3(double v) { return round(v, 3); }

    public static String fmt(double v) {
        java.text.DecimalFormat df = new java.text.DecimalFormat("#,##0.###",
                java.text.DecimalFormatSymbols.getInstance(new java.util.Locale("pt", "BR")));
        return df.format(v);
    }
}
