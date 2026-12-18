package fiscal;

import fiscal.sefaz.SefazNfeClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * ============================================================================
 *  CANCELAMENTO DE NF-e / NFC-e NA SEFAZ (evento 110111) - regras e banco
 * ============================================================================
 *  1. confere a situacao da nota na SEFAZ pela chave (se ja estiver cancelada, so acerta o banco);
 *  2. envia o evento de cancelamento assinado com o certificado A1;
 *  3. grava o XML do evento (procEventoNFe) ao lado do XML da nota: PASTA_NFCE/CNPJ/xml/CHAVE-cancelamento.xml;
 *  4. marca a nota como CANCELADA em nfce_notas, notas_fiscais e fat_nota (Faturamento);
 *  5. grava a auditoria em nota_cancelamento (justificativa, protocolo, administrador, usuario).
 *
 *  Pode ser repetido sem risco: se a SEFAZ cancelou mas o banco nao foi atualizado (queda de rede/luz),
 *  o proximo "Cancelar" encontra a nota cancelada na SEFAZ e so acerta o banco.
 *
 *  O cancelamento FISCAL nao mexe no pedido nem no estoque: depois dele o pedido fica liberado
 *  no modulo Cancelamento de Pedido (que devolve o estoque e estorna o cliente).
 * ============================================================================
 */
public class CancelamentoNotaService {

    /** Prazo usual: NFC-e 30 minutos; NF-e 24 horas (a SEFAZ rejeita fora do prazo - 501). */
    public static final long PRAZO_NFCE_MIN = 30;
    public static final long PRAZO_NFE_MIN = 24 * 60;

    private final SefazNfeClient sefaz = new SefazNfeClient();

    public static class Nota {
        public int idNota;
        public String modelo = "65";
        public int serie;
        public int numero;
        public String status = "";
        public String chave = "";
        public String protocolo = "";
        public String cpfCnpj = "";
        public String cliente = "";
        public BigDecimal valor = BigDecimal.ZERO;
        public Timestamp emissao;
        public int idPedidoFiscal;
        /** Faturamento (fat_nota) ou caixa. */
        public String origem = "";

        public boolean nfce() { return "65".equals(modelo); }
        public String tipo() { return nfce() ? "NFC-e" : "NF-e"; }
        public boolean autorizada() { return "AUTORIZADA".equalsIgnoreCase(status); }
        public boolean cancelada() { return "CANCELADA".equalsIgnoreCase(status); }

        public long minutos() {
            return emissao == null ? 0 : Math.max(0, (System.currentTimeMillis() - emissao.getTime()) / 60_000L);
        }

        public long prazoMinutos() { return nfce() ? PRAZO_NFCE_MIN : PRAZO_NFE_MIN; }

        public boolean foraDoPrazo() { return minutos() > prazoMinutos(); }

        public String tempoTexto() {
            long m = minutos();
            if (m < 60) return m + " min";
            if (m < 48 * 60) return (m / 60) + " h " + (m % 60) + " min";
            return (m / (24 * 60)) + " dias";
        }
    }

    public static class Resultado {
        public boolean cancelada;
        /** A nota ja estava cancelada na SEFAZ: so o banco foi acertado. */
        public boolean jaEstavaCancelada;
        public String cStat = "", motivo = "", protocolo = "";
        public String caminhoXml = "";
        public final List<String> avisos = new ArrayList<>();
    }

    public static class Registro {
        public Timestamp data;
        public String modelo = "", chave = "", protocolo = "", justificativa = "", admin = "", usuario = "";
        public int numero, serie;
        public BigDecimal valor = BigDecimal.ZERO;
    }

    // =====================================================================
    // ESTRUTURA
    // =====================================================================

    private static volatile boolean estruturaOk;

    static void garantirEstrutura(Connection c) throws Exception {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS nota_cancelamento ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, ID_NOTA INT NULL, MODELO CHAR(2) NOT NULL, SERIE INT NULL,"
                    + " NUMERO INT NULL, CHAVE CHAR(44) NOT NULL, PROTOCOLO_AUTORIZACAO VARCHAR(20) NULL,"
                    + " PROTOCOLO_CANCELAMENTO VARCHAR(20) NULL, CSTAT VARCHAR(5) NULL, JUSTIFICATIVA VARCHAR(255) NOT NULL,"
                    + " ADMIN VARCHAR(60) NULL, USUARIO VARCHAR(60) NULL, VALOR DECIMAL(12,2) NULL, CAMINHO_XML VARCHAR(300) NULL,"
                    + " DATA DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE KEY uk_cancel_chave (CHAVE), INDEX idx_cancel_data (DATA))");
        }
        estruturaOk = true;
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================

    /**
     * Notas do periodo (nfce_notas: NFC-e do caixa e NF-e do caixa / Faturamento).
     * @param modelo "65", "55" ou null (todas)
     * @param busca  numero da nota, CPF/CNPJ, nome do cliente ou chave (opcional)
     */
    public List<Nota> listar(Date inicio, Date fim, String modelo, String busca, boolean incluirCanceladas) throws Exception {
        List<Nota> lista = new ArrayList<>();
        try (Connection c = util.Conexao.getConexao()) {
            boolean temNf = tabelaExiste(c, "notas_fiscais");
            boolean temFat = tabelaExiste(c, "fat_nota");
            String nomeCli = temFat && temNf ? "COALESCE(f.NOME_CLIENTE, nf.cliente_nome, '')"
                    : temFat ? "COALESCE(f.NOME_CLIENTE, '')" : temNf ? "COALESCE(nf.cliente_nome, '')" : "''";
            StringBuilder sql = new StringBuilder("SELECT n.ID_NOTA, n.MODELO, n.SERIE, n.NUMERO, n.STATUS, n.CHAVE, n.PROTOCOLO, "
                    + "n.CPF_CNPJ_DEST, n.VALOR_TOTAL, n.DATA_EMISSAO, n.ID_PEDIDO, ")
                    .append(nomeCli).append(" AS CLIENTE, ")
                    .append(temFat ? "f.ID_FAT" : "NULL").append(" AS ID_FAT")
                    .append(temFat ? ", f.DATA_AUTORIZACAO AS DT_AUT" : ", NULL AS DT_AUT")
                    .append(temFat ? ", f.VALOR_TOTAL AS VALOR_FAT" : ", NULL AS VALOR_FAT")
                    .append(" FROM nfce_notas n");
            // BINARY: a chave so tem numeros; evita "Illegal mix of collations" entre tabelas criadas em epocas diferentes
            if (temFat) sql.append(" LEFT JOIN fat_nota f ON BINARY f.CHAVE = BINARY n.CHAVE");
            if (temNf) sql.append(" LEFT JOIN notas_fiscais nf ON nf.id = (SELECT MAX(x.id) FROM notas_fiscais x WHERE BINARY x.chave_acesso = BINARY n.CHAVE)");
            sql.append(" WHERE n.CHAVE IS NOT NULL AND n.CHAVE <> ''")
                    .append(incluirCanceladas ? " AND n.STATUS IN ('AUTORIZADA','CANCELADA')" : " AND n.STATUS = 'AUTORIZADA'");
            List<Object> par = new ArrayList<>();
            String b = busca == null ? "" : busca.trim();
            String num = b.replaceAll("[^0-9]", "");
            if (!b.isEmpty()) {
                if (num.length() == 44) {
                    sql.append(" AND n.CHAVE = ?");
                    par.add(num);
                } else if (!num.isEmpty() && num.equals(b.replaceAll("[.\\-/ ]", "")) && num.length() <= 9) {
                    sql.append(" AND n.NUMERO = ?");
                    par.add(Integer.parseInt(num));
                } else if (num.length() == 11 || num.length() == 14) {
                    sql.append(" AND n.CPF_CNPJ_DEST = ?");
                    par.add(num);
                } else {
                    sql.append(" AND ").append(nomeCli).append(" LIKE ?");
                    par.add("%" + b + "%");
                }
            }
            if (num.length() != 44 && !(b.length() > 0 && num.length() > 0 && num.length() <= 9)) {
                sql.append(" AND n.DATA_EMISSAO >= ? AND n.DATA_EMISSAO < DATE_ADD(?, INTERVAL 1 DAY)");
                par.add(new java.sql.Date(inicio.getTime()));
                par.add(new java.sql.Date(fim.getTime()));
            }
            if (modelo != null) {
                sql.append(" AND n.MODELO = ?");
                par.add(modelo);
            }
            sql.append(" ORDER BY n.DATA_EMISSAO DESC, n.NUMERO DESC LIMIT 500");
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Nota n = new Nota();
                        n.idNota = rs.getInt("ID_NOTA");
                        n.modelo = nv(rs.getString("MODELO")).trim();
                        n.serie = rs.getInt("SERIE");
                        n.numero = rs.getInt("NUMERO");
                        n.status = nv(rs.getString("STATUS"));
                        n.chave = nv(rs.getString("CHAVE")).trim();
                        n.protocolo = nv(rs.getString("PROTOCOLO")).trim();
                        n.cpfCnpj = nv(rs.getString("CPF_CNPJ_DEST"));
                        n.valor = rs.getBigDecimal("VALOR_TOTAL");
                        if (n.valor == null) n.valor = rs.getBigDecimal("VALOR_FAT");
                        if (n.valor == null) n.valor = BigDecimal.ZERO;
                        n.emissao = util.DataBanco.ler(rs, "DT_AUT") != null ? util.DataBanco.ler(rs, "DT_AUT") : util.DataBanco.ler(rs, "DATA_EMISSAO");
                        n.idPedidoFiscal = rs.getInt("ID_PEDIDO");
                        n.cliente = nv(rs.getString("CLIENTE"));
                        n.origem = rs.getObject("ID_FAT") != null ? "Faturamento" : "Caixa";
                        lista.add(n);
                    }
                }
            }
        }
        return lista;
    }

    /** Pedidos de venda (tabela vendas) ligados a nota, para o cancelamento do pedido depois. */
    public List<Long> pedidosDaNota(Nota n) {
        Set<Long> ids = new LinkedHashSet<>();
        try (Connection c = util.Conexao.getConexao()) {
            if (tabelaExiste(c, "venda_documento_fiscal")) {
                try (PreparedStatement ps = c.prepareStatement("SELECT venda_id FROM venda_documento_fiscal WHERE chave = ?")) {
                    ps.setString(1, n.chave);
                    try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getLong(1)); }
                }
            }
            if (tabelaExiste(c, "fat_nota") && tabelaExiste(c, "fat_nota_pedido")) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT fp.ID_VENDA FROM fat_nota f JOIN fat_nota_pedido fp ON fp.ID_FAT = f.ID_FAT WHERE f.CHAVE = ?")) {
                    ps.setString(1, n.chave);
                    try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getLong(1)); }
                }
            }
        } catch (Exception e) {
            System.err.println("[Cancelamento NF] pedidos da nota: " + e.getMessage());
        }
        return new ArrayList<>(ids);
    }

    public List<Registro> historico(Date inicio, Date fim) throws Exception {
        List<Registro> l = new ArrayList<>();
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT DATA, MODELO, SERIE, NUMERO, CHAVE, PROTOCOLO_CANCELAMENTO, "
                    + "JUSTIFICATIVA, ADMIN, USUARIO, VALOR FROM nota_cancelamento WHERE DATA >= ? AND DATA < DATE_ADD(?, INTERVAL 1 DAY) "
                    + "ORDER BY DATA DESC LIMIT 1000")) {
                ps.setDate(1, new java.sql.Date(inicio.getTime()));
                ps.setDate(2, new java.sql.Date(fim.getTime()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Registro r = new Registro();
                        r.data = util.DataBanco.ler(rs, 1);
                        r.modelo = nv(rs.getString(2));
                        r.serie = rs.getInt(3);
                        r.numero = rs.getInt(4);
                        r.chave = nv(rs.getString(5));
                        r.protocolo = nv(rs.getString(6));
                        r.justificativa = nv(rs.getString(7));
                        r.admin = nv(rs.getString(8));
                        r.usuario = nv(rs.getString(9));
                        r.valor = rs.getBigDecimal(10) == null ? BigDecimal.ZERO : rs.getBigDecimal(10);
                        l.add(r);
                    }
                }
            }
        }
        return l;
    }

    /** Situacao na SEFAZ ("cStat - motivo"), para o botao Consultar. */
    public String consultar(Nota n) {
        RetornoNfce r = sefaz.consultarProtocolo(n.chave);
        if (r.semResposta) return r.motivo;
        return r.cStat + " - " + r.motivo + (r.protocolo.isEmpty() ? "" : " | protocolo " + r.protocolo);
    }

    // =====================================================================
    // CANCELAMENTO
    // =====================================================================

    public static String limparJustificativa(String j) {
        return j == null ? "" : j.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s+", " ").trim();
    }

    /**
     * Cancela a nota na SEFAZ e acerta o banco.
     * @param admin administrador que autorizou (senha ja conferida)
     */
    public Resultado cancelar(Nota n, String justificativa, String admin, String usuario) throws Exception {
        String just = limparJustificativa(justificativa);
        if (just.length() < 15) throw new Exception("A justificativa precisa ter pelo menos 15 caracteres (tem " + just.length() + ").");
        if (just.length() > 255) throw new Exception("A justificativa pode ter no máximo 255 caracteres.");
        if (n.chave == null || !n.chave.matches("\\d{44}")) throw new Exception("A nota não tem chave de acesso válida.");
        ConfigFiscal.carregar();

        Resultado res = new Resultado();
        // 1) situacao atual na SEFAZ
        RetornoNfce sit = sefaz.consultarProtocolo(n.chave);
        if (sit.semResposta) {
            throw new Exception("A SEFAZ não respondeu à consulta da nota. Nada foi cancelado.\n" + sit.motivo);
        }
        if (canceladaNaSefaz(sit.cStat)) {
            res.cancelada = true;
            res.jaEstavaCancelada = true;
            res.cStat = sit.cStat;
            res.motivo = sit.motivo;
            gravarBanco(n, res, just + " (cancelamento já registrado na SEFAZ)", admin, usuario);
            return res;
        }
        String protAut = !sit.protocolo.isEmpty() ? sit.protocolo : n.protocolo;
        if (!sit.autorizada || protAut.isEmpty()) {
            throw new Exception("A SEFAZ não confirmou esta nota como autorizada: " + sit.cStat + " - " + sit.motivo
                    + "\nNada foi cancelado.");
        }

        // 2) evento de cancelamento
        SefazNfeClient.ResultadoEvento ev = sefaz.cancelar(n.chave, protAut, just);
        res.cStat = ev.cStat;
        res.motivo = ev.motivo;
        res.protocolo = ev.protocolo;
        if (!ev.sucesso) {
            if ("573".equals(ev.cStat) || "580".equals(ev.cStat)) {
                // evento ja registrado antes (envio anterior sem resposta): confirma pela consulta
                RetornoNfce de = sefaz.consultarProtocolo(n.chave);
                if (!de.semResposta && canceladaNaSefaz(de.cStat)) {
                    res.cancelada = true;
                    res.jaEstavaCancelada = true;
                    gravarBanco(n, res, just, admin, usuario);
                    return res;
                }
            }
            return res;   // rejeitado: quem chama mostra cStat / motivo
        }
        res.cancelada = true;

        // 3) XML do evento ao lado do XML da nota
        try {
            Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
            Files.createDirectories(pasta);
            Path arq = pasta.resolve(n.chave + "-cancelamento.xml");
            Files.write(arq, ev.xml.getBytes(StandardCharsets.UTF_8));
            res.caminhoXml = arq.toString();
            XmlMensal.gravar(n.chave, n.chave + "-cancelamento.xml", ev.xml);
        } catch (Exception e) {
            res.avisos.add("A nota foi cancelada, mas o XML do cancelamento não foi gravado: " + e.getMessage());
        }

        // 4) banco
        gravarBanco(n, res, just, admin, usuario);
        return res;
    }

    /** 101 / 151 / 155 = nota cancelada na SEFAZ. */
    static boolean canceladaNaSefaz(String cStat) {
        return "101".equals(cStat) || "151".equals(cStat) || "155".equals(cStat);
    }

    private void gravarBanco(Nota n, Resultado res, String just, String admin, String usuario) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            c.setAutoCommit(false);
            try {
                String motivo = corta("CANCELADA" + (res.protocolo.isEmpty() ? "" : " - protocolo " + res.protocolo) + " - " + just, 500);
                try (PreparedStatement ps = c.prepareStatement("UPDATE nfce_notas SET STATUS = 'CANCELADA', MOTIVO = ? WHERE CHAVE = ?")) {
                    ps.setString(1, motivo);
                    ps.setString(2, n.chave);
                    ps.executeUpdate();
                }
                if (tabelaExiste(c, "notas_fiscais")) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE notas_fiscais SET status = 'CANCELADA' WHERE chave_acesso = ?")) {
                        ps.setString(1, n.chave);
                        ps.executeUpdate();
                    }
                }
                if (tabelaExiste(c, "fat_nota")) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fat_nota SET STATUS = 'CANCELADA', MOTIVO = ? WHERE CHAVE = ?")) {
                        ps.setString(1, motivo);
                        ps.setString(2, n.chave);
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO nota_cancelamento (ID_NOTA, MODELO, SERIE, NUMERO, CHAVE, "
                        + "PROTOCOLO_AUTORIZACAO, PROTOCOLO_CANCELAMENTO, CSTAT, JUSTIFICATIVA, ADMIN, USUARIO, VALOR, CAMINHO_XML) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                        + "PROTOCOLO_CANCELAMENTO = COALESCE(NULLIF(VALUES(PROTOCOLO_CANCELAMENTO),''), PROTOCOLO_CANCELAMENTO), "
                        + "CAMINHO_XML = COALESCE(NULLIF(VALUES(CAMINHO_XML),''), CAMINHO_XML)")) {
                    ps.setInt(1, n.idNota);
                    ps.setString(2, n.modelo);
                    ps.setInt(3, n.serie);
                    ps.setInt(4, n.numero);
                    ps.setString(5, n.chave);
                    ps.setString(6, n.protocolo);
                    ps.setString(7, res.protocolo);
                    ps.setString(8, res.cStat);
                    ps.setString(9, corta(just, 255));
                    ps.setString(10, corta(admin, 60));
                    ps.setString(11, corta(usuario, 60));
                    ps.setBigDecimal(12, n.valor);
                    ps.setString(13, res.caminhoXml);
                    ps.executeUpdate();
                }
                c.commit();
                n.status = "CANCELADA";
            } catch (Exception e) {
                c.rollback();
                throw new Exception("A nota FOI cancelada na SEFAZ, mas o banco não foi atualizado: " + e.getMessage()
                        + "\nClique em Cancelar de novo: o sistema vê que já está cancelada e só acerta o banco.", e);
            }
        }
    }

    // =====================================================================

    static boolean tabelaExiste(Connection c, String tabela) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static String corta(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
