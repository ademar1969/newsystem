package entrada;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * Banco do módulo Notas da SEFAZ. As tabelas são criadas sozinhas na primeira vez:
 *
 *  sefaz_dfe           : uma linha por nota (resumo, XML completo, situação, manifestação)
 *  sefaz_dfe_controle  : último NSU recebido e horário liberado para a próxima consulta (por CNPJ/ambiente)
 *  sefaz_dfe_log       : auditoria - quem consultou, manifestou, importou ou integrou cada nota
 *
 * A integração com o estoque é verificada na tabela notas_entrada (coluna CHAVE) do módulo Entrada de NF-e.
 */
public class NotasSefazRepository {

    private static volatile boolean tabelasOk = false;
    /** A tabela notas_entrada (módulo Entrada de NF-e) existe? Se não existir, nenhuma nota aparece como integrada. */
    private static volatile boolean temNotasEntrada = false;

    /** Controle do NSU por CNPJ e ambiente. */
    public static class Controle {
        public String cnpj = "";
        public int tpAmb = 1;
        public String ultNsu = "0";
        public String maxNsu = "0";
        public Timestamp ultimaConsulta;
        /** Antes deste horário a SEFAZ não deve ser consultada (evita o bloqueio 656). */
        public Timestamp proximaConsulta;
        public String ultimoCStat = "";
        public String ultimoMotivo = "";
    }

    /** Filtros da tela. */
    public static class Filtro {
        public String cnpjLoja = "";
        public int tpAmb = 1;
        public java.util.Date de;
        public java.util.Date ate;
        public String situacao = "TODAS";   // TODAS, PENDENTES, SEM_XML, COM_XML, INTEGRADAS, CANCELADAS
        public String texto = "";
    }

    protected Connection conexao() throws Exception {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new Exception("util.Conexao.getConexao() retornou null.");
        garantirTabelas(c);
        return c;
    }

    public static synchronized void garantirTabelas(Connection c) throws SQLException {
        if (tabelasOk) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS sefaz_dfe (" +
                    " chave CHAR(44) NOT NULL PRIMARY KEY," +
                    " tp_amb TINYINT NOT NULL DEFAULT 1," +
                    " cnpj_loja VARCHAR(14) NOT NULL," +
                    " nsu VARCHAR(15) NULL," +
                    " modelo VARCHAR(2) NULL," +
                    " serie VARCHAR(3) NULL," +
                    " numero VARCHAR(9) NULL," +
                    " cnpj_emitente VARCHAR(14) NULL," +
                    " nome_emitente VARCHAR(120) NULL," +
                    " ie_emitente VARCHAR(20) NULL," +
                    " cnpj_destinatario VARCHAR(14) NULL," +
                    " data_emissao DATETIME NULL," +
                    " valor DECIMAL(15,2) NOT NULL DEFAULT 0," +
                    " tipo_nf CHAR(1) NULL," +
                    " situacao VARCHAR(12) NOT NULL DEFAULT 'AUTORIZADA'," +
                    " protocolo VARCHAR(20) NULL," +
                    " manifestacao VARCHAR(6) NULL," +
                    " data_manifestacao DATETIME NULL," +
                    " xml_resumo MEDIUMTEXT NULL," +
                    " xml_completo MEDIUMTEXT NULL," +
                    " origem VARCHAR(10) NOT NULL DEFAULT 'SEFAZ'," +
                    " assinatura VARCHAR(15) NULL," +
                    " data_consulta DATETIME NULL," +
                    " KEY idx_dfe_loja (cnpj_loja, tp_amb, data_emissao)," +
                    " KEY idx_dfe_emit (cnpj_emitente))");
            st.execute("CREATE TABLE IF NOT EXISTS sefaz_dfe_controle (" +
                    " cnpj_loja VARCHAR(14) NOT NULL," +
                    " tp_amb TINYINT NOT NULL," +
                    " ult_nsu VARCHAR(15) NOT NULL DEFAULT '0'," +
                    " max_nsu VARCHAR(15) NOT NULL DEFAULT '0'," +
                    " ultima_consulta DATETIME NULL," +
                    " proxima_consulta DATETIME NULL," +
                    " ultimo_cstat VARCHAR(5) NULL," +
                    " ultimo_motivo VARCHAR(255) NULL," +
                    " PRIMARY KEY (cnpj_loja, tp_amb))");
            st.execute("CREATE TABLE IF NOT EXISTS sefaz_dfe_log (" +
                    " id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                    " data DATETIME NOT NULL," +
                    " cnpj_loja VARCHAR(14) NULL," +
                    " usuario VARCHAR(60) NULL," +
                    " autorizado_por VARCHAR(60) NULL," +
                    " acao VARCHAR(30) NOT NULL," +
                    " chave CHAR(44) NULL," +
                    " cstat VARCHAR(5) NULL," +
                    " xmotivo VARCHAR(255) NULL," +
                    " detalhe VARCHAR(255) NULL," +
                    " KEY idx_dfelog_acao (cnpj_loja, acao, data)," +
                    " KEY idx_dfelog_chave (chave))");
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notas_entrada'")) {
                temNotasEntrada = rs.next() && rs.getInt(1) > 0;
            }
        }
        tabelasOk = true;
    }

    // =========================================================================
    // CONTROLE DO NSU
    // =========================================================================
    public Controle lerControle(String cnpj, int tpAmb) throws Exception {
        Controle k = new Controle();
        k.cnpj = cnpj;
        k.tpAmb = tpAmb;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM sefaz_dfe_controle WHERE cnpj_loja = ? AND tp_amb = ?")) {
            ps.setString(1, cnpj);
            ps.setInt(2, tpAmb);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    k.ultNsu = rs.getString("ult_nsu");
                    k.maxNsu = rs.getString("max_nsu");
                    k.ultimaConsulta = rs.getTimestamp("ultima_consulta");
                    k.proximaConsulta = rs.getTimestamp("proxima_consulta");
                    k.ultimoCStat = nv(rs.getString("ultimo_cstat"));
                    k.ultimoMotivo = nv(rs.getString("ultimo_motivo"));
                }
            }
        }
        return k;
    }

    public void gravarControle(Controle k) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sefaz_dfe_controle (cnpj_loja, tp_amb, ult_nsu, max_nsu, ultima_consulta, proxima_consulta, "
                        + "ultimo_cstat, ultimo_motivo) VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                        + "ult_nsu = VALUES(ult_nsu), max_nsu = VALUES(max_nsu), ultima_consulta = VALUES(ultima_consulta), "
                        + "proxima_consulta = VALUES(proxima_consulta), ultimo_cstat = VALUES(ultimo_cstat), "
                        + "ultimo_motivo = VALUES(ultimo_motivo)")) {
            ps.setString(1, k.cnpj);
            ps.setInt(2, k.tpAmb);
            ps.setString(3, k.ultNsu);
            ps.setString(4, k.maxNsu);
            ps.setTimestamp(5, k.ultimaConsulta);
            ps.setTimestamp(6, k.proximaConsulta);
            ps.setString(7, corta(k.ultimoCStat, 5));
            ps.setString(8, corta(k.ultimoMotivo, 255));
            ps.executeUpdate();
        }
    }

    // =========================================================================
    // TRAVA ENTRE TERMINAIS (só um computador consulta a SEFAZ por vez)
    // =========================================================================
    /**
     * Tenta pegar a trava do MySQL (GET_LOCK). Devolve a conexão que segura a trava,
     * ou null se outro terminal estiver consultando agora. Libere com liberarTrava().
     * Sem a trava, dois terminais poderiam pedir o mesmo NSU e a SEFAZ bloquearia o CNPJ (656).
     */
    public Connection obterTrava(String cnpj, int tpAmb) throws Exception {
        Connection c = conexao();
        try (PreparedStatement ps = c.prepareStatement("SELECT GET_LOCK(?, 0)")) {
            ps.setString(1, nomeTrava(cnpj, tpAmb));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) == 1) return c;
            }
        }
        c.close();
        return null;
    }

    public void liberarTrava(Connection c, String cnpj, int tpAmb) {
        if (c == null) return;
        try (PreparedStatement ps = c.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, nomeTrava(cnpj, tpAmb));
            ps.executeQuery().close();
        } catch (Exception ignored) {
        } finally {
            try { c.close(); } catch (Exception ignored) { }
        }
    }

    private static String nomeTrava(String cnpj, int tpAmb) {
        return "newsystem_sefaz_dfe_" + cnpj + "_" + tpAmb;
    }

    // =========================================================================
    // NOTAS
    // =========================================================================
    /**
     * Grava/atualiza a nota sem perder informação: não apaga o XML completo já baixado,
     * não "descancela" uma nota e mantém a manifestação já registrada.
     */
    public void salvarNota(NotaSefaz n, String cnpjLoja, int tpAmb) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sefaz_dfe (chave, tp_amb, cnpj_loja, nsu, modelo, serie, numero, cnpj_emitente, nome_emitente, "
                        + "ie_emitente, cnpj_destinatario, data_emissao, valor, tipo_nf, situacao, protocolo, xml_resumo, "
                        + "xml_completo, origem, assinatura, data_consulta) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE "
                        + "nsu = IF(VALUES(nsu) IS NULL OR VALUES(nsu) = '', nsu, VALUES(nsu)), "
                        + "modelo = IF(VALUES(modelo) = '', modelo, VALUES(modelo)), "
                        + "serie = IF(VALUES(serie) = '', serie, VALUES(serie)), "
                        + "numero = IF(VALUES(numero) = '', numero, VALUES(numero)), "
                        + "nome_emitente = IF(VALUES(nome_emitente) = '', nome_emitente, VALUES(nome_emitente)), "
                        + "ie_emitente = IF(VALUES(ie_emitente) = '', ie_emitente, VALUES(ie_emitente)), "
                        + "cnpj_destinatario = IF(VALUES(cnpj_destinatario) = '', cnpj_destinatario, VALUES(cnpj_destinatario)), "
                        + "data_emissao = COALESCE(VALUES(data_emissao), data_emissao), "
                        + "valor = IF(VALUES(valor) = 0, valor, VALUES(valor)), "
                        + "tipo_nf = IF(VALUES(tipo_nf) = '', tipo_nf, VALUES(tipo_nf)), "
                        + "situacao = IF(situacao = 'CANCELADA', situacao, VALUES(situacao)), "
                        + "protocolo = IF(VALUES(protocolo) = '', protocolo, VALUES(protocolo)), "
                        + "xml_resumo = COALESCE(VALUES(xml_resumo), xml_resumo), "
                        + "assinatura = IF(VALUES(xml_completo) IS NULL, assinatura, VALUES(assinatura)), "
                        + "xml_completo = COALESCE(VALUES(xml_completo), xml_completo), "
                        + "origem = IF(origem = 'SEFAZ', origem, VALUES(origem)), "
                        + "data_consulta = VALUES(data_consulta)")) {
            int i = 1;
            ps.setString(i++, n.chave);
            ps.setInt(i++, tpAmb);
            ps.setString(i++, cnpjLoja);
            ps.setString(i++, nv(n.nsu));
            ps.setString(i++, corta(n.modelo, 2));
            ps.setString(i++, corta(n.serie, 3));
            ps.setString(i++, corta(n.numero, 9));
            ps.setString(i++, corta(n.cnpjEmitente, 14));
            ps.setString(i++, corta(n.nomeEmitente, 120));
            ps.setString(i++, corta(n.ieEmitente, 20));
            ps.setString(i++, corta(n.cnpjDestinatario, 14));
            ps.setTimestamp(i++, n.dataEmissao);
            ps.setBigDecimal(i++, n.valor);
            ps.setString(i++, corta(n.tipoNF, 1));
            ps.setString(i++, n.situacao);
            ps.setString(i++, corta(n.protocolo, 20));
            ps.setString(i++, n.xmlResumo);
            ps.setString(i++, n.xmlCompleto != null && !n.xmlCompleto.isEmpty() ? n.xmlCompleto : null);
            ps.setString(i++, n.origem);
            ps.setString(i++, nv(n.assinatura));
            ps.setTimestamp(i, agora());
            ps.executeUpdate();
        }
    }

    /** Evento recebido da SEFAZ: cancelamento muda a situação; 2102xx = manifestação da loja. */
    public void aplicarEvento(LeitorDocumentoSefaz.Evento e, String cnpjLoja, int tpAmb) throws Exception {
        if (!NotaSefaz.chaveValida(e.chave)) return;
        boolean cancelamento = "110111".equals(e.tpEvento);
        boolean manifestacao = e.tpEvento.startsWith("2102");
        if (!cancelamento && !manifestacao) return;

        // garante a linha (o evento pode chegar antes do resumo)
        NotaSefaz base = new NotaSefaz();
        base.chave = e.chave;
        base.completarPelaChave();
        salvarNota(base, cnpjLoja, tpAmb);

        if (cancelamento) {
            try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                    "UPDATE sefaz_dfe SET situacao = 'CANCELADA' WHERE chave = ?")) {
                ps.setString(1, e.chave);
                ps.executeUpdate();
            }
        } else {
            registrarManifestacao(e.chave, e.tpEvento, e.dataEvento);
        }
    }

    /** Guarda a manifestação mais recente (não volta para um evento mais antigo). */
    public void registrarManifestacao(String chave, String tpEvento, Timestamp data) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE sefaz_dfe SET manifestacao = ?, data_manifestacao = ? WHERE chave = ? "
                        + "AND (data_manifestacao IS NULL OR data_manifestacao <= ?)")) {
            Timestamp d = data == null ? agora() : data;
            ps.setString(1, tpEvento);
            ps.setTimestamp(2, d);
            ps.setString(3, chave);
            ps.setTimestamp(4, d);
            ps.executeUpdate();
        }
    }

    /** Lista para a tela (sem os XML, que são carregados só quando precisa). */
    public List<NotaSefaz> listar(Filtro f) throws Exception {
        StringBuilder sql = new StringBuilder(
                "SELECT s.chave, s.nsu, s.modelo, s.serie, s.numero, s.cnpj_emitente, s.nome_emitente, s.ie_emitente, "
                        + "s.cnpj_destinatario, s.data_emissao, s.valor, s.tipo_nf, s.situacao, s.protocolo, s.manifestacao, "
                        + "s.data_manifestacao, s.origem, s.assinatura, s.data_consulta, "
                        + "(s.xml_completo IS NOT NULL) AS tem_xml, "
                        + (temNotasEntrada
                        ? "(SELECT MAX(ne.DATA_ENTRADA) FROM notas_entrada ne WHERE ne.CHAVE = s.chave)" : "NULL")
                        + " AS data_importacao FROM sefaz_dfe s WHERE s.cnpj_loja = ? AND s.tp_amb = ?");
        List<Object> p = new ArrayList<>();
        p.add(f.cnpjLoja);
        p.add(f.tpAmb);
        if (f.de != null) { sql.append(" AND s.data_emissao >= ?"); p.add(new Timestamp(inicioDia(f.de))); }
        if (f.ate != null) { sql.append(" AND s.data_emissao < ?"); p.add(new Timestamp(inicioDia(f.ate) + 86_400_000L)); }
        String t = f.texto == null ? "" : f.texto.trim();
        if (!t.isEmpty()) {
            // Nome do fornecedor sempre; CNPJ / número / chave só quando o texto tem dígitos
            // (senão "LIKE '%%'" traria todas as notas).
            sql.append(" AND (s.nome_emitente LIKE ?");
            p.add("%" + t + "%");
            String digitos = t.replaceAll("[^0-9]", "");
            if (!digitos.isEmpty()) {
                sql.append(" OR s.cnpj_emitente LIKE ? OR s.numero = ? OR s.chave LIKE ?");
                p.add("%" + digitos + "%");
                p.add(digitos.replaceFirst("^0+(?=\\d)", ""));
                p.add("%" + digitos + "%");
            }
            sql.append(")");
        }
        switch (f.situacao == null ? "TODAS" : f.situacao) {
            case "PENDENTES":   // autorizadas e ainda fora do estoque
                sql.append(" AND s.situacao = 'AUTORIZADA'");
                if (temNotasEntrada) sql.append(" AND NOT EXISTS (SELECT 1 FROM notas_entrada ne WHERE ne.CHAVE = s.chave)");
                break;
            case "SEM_XML":
                sql.append(" AND s.xml_completo IS NULL AND s.situacao = 'AUTORIZADA'");
                break;
            case "COM_XML":
                sql.append(" AND s.xml_completo IS NOT NULL");
                break;
            case "INTEGRADAS":
                sql.append(temNotasEntrada ? " AND EXISTS (SELECT 1 FROM notas_entrada ne WHERE ne.CHAVE = s.chave)" : " AND 1 = 0");
                break;
            case "CANCELADAS":
                sql.append(" AND s.situacao <> 'AUTORIZADA'");
                break;
            default:
                break;
        }
        sql.append(" ORDER BY s.data_emissao DESC, s.numero DESC LIMIT 2000");

        List<NotaSefaz> lista = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < p.size(); i++) ps.setObject(i + 1, p.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NotaSefaz n = new NotaSefaz();
                    n.chave = rs.getString("chave");
                    n.nsu = nv(rs.getString("nsu"));
                    n.modelo = nv(rs.getString("modelo"));
                    n.serie = nv(rs.getString("serie"));
                    n.numero = nv(rs.getString("numero"));
                    n.cnpjEmitente = nv(rs.getString("cnpj_emitente"));
                    n.nomeEmitente = nv(rs.getString("nome_emitente"));
                    n.ieEmitente = nv(rs.getString("ie_emitente"));
                    n.cnpjDestinatario = nv(rs.getString("cnpj_destinatario"));
                    n.dataEmissao = rs.getTimestamp("data_emissao");
                    n.valor = rs.getBigDecimal("valor");
                    n.tipoNF = nv(rs.getString("tipo_nf"));
                    n.situacao = nv(rs.getString("situacao"));
                    n.protocolo = nv(rs.getString("protocolo"));
                    n.manifestacao = nv(rs.getString("manifestacao"));
                    n.dataManifestacao = rs.getTimestamp("data_manifestacao");
                    n.origem = nv(rs.getString("origem"));
                    n.assinatura = nv(rs.getString("assinatura"));
                    n.dataConsulta = rs.getTimestamp("data_consulta");
                    n.possuiXmlNoBanco = rs.getBoolean("tem_xml");   // o XML é lido em carregarXml()
                    n.dataImportacao = rs.getTimestamp("data_importacao");
                    lista.add(n);
                }
            }
        }
        return lista;
    }

    /** XML completo da nota (null se ainda só tiver o resumo). */
    public String carregarXml(String chave) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT xml_completo FROM sefaz_dfe WHERE chave = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** Data em que a nota entrou no estoque (Entrada de NF-e), ou null. */
    public Timestamp dataImportacao(String chave) throws Exception {
        try (Connection c = conexao()) {
            if (!temNotasEntrada) return null;
        }
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT MAX(DATA_ENTRADA) FROM notas_entrada WHERE CHAVE = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getTimestamp(1) : null;
            }
        }
    }

    // =========================================================================
    // AUDITORIA / LIMITES
    // =========================================================================
    public void log(String cnpjLoja, String usuario, String autorizadoPor, String acao, String chave,
                    String cStat, String xMotivo, String detalhe) {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sefaz_dfe_log (data, cnpj_loja, usuario, autorizado_por, acao, chave, cstat, xmotivo, detalhe) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)")) {
            ps.setTimestamp(1, agora());
            ps.setString(2, corta(cnpjLoja, 14));
            ps.setString(3, corta(usuario, 60));
            ps.setString(4, corta(autorizadoPor, 60));
            ps.setString(5, corta(acao, 30));
            ps.setString(6, chave != null && chave.length() == 44 ? chave : null);
            ps.setString(7, corta(cStat, 5));
            ps.setString(8, corta(xMotivo, 255));
            ps.setString(9, corta(detalhe, 255));
            ps.executeUpdate();
        } catch (Exception e) {
            System.err.println("[SEFAZ] Falha ao gravar auditoria: " + e.getMessage());
        }
    }

    /** Consultas por chave na última hora (todos os terminais): a SEFAZ aceita no máximo 20. */
    public int consultasPorChaveUltimaHora(String cnpjLoja) throws Exception {
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM sefaz_dfe_log WHERE cnpj_loja = ? AND acao = 'CONSULTA_CHAVE' AND data > ?")) {
            ps.setString(1, cnpjLoja);
            ps.setTimestamp(2, new Timestamp(System.currentTimeMillis() - 3_600_000L));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // =========================================================================
    protected Timestamp agora() { return new Timestamp(System.currentTimeMillis()); }

    static String nv(String s) { return s == null ? "" : s; }

    static String corta(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static long inicioDia(java.util.Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
}
