package fiscal;

import fiscal.sefaz.SefazNfeClient;

import java.io.File;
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
import java.util.List;

/**
 * ============================================================================
 *  CARTA DE CORRECAO ELETRONICA - CC-e (evento 110110) - regras e banco
 * ============================================================================
 *  - So para NF-e (modelo 55) AUTORIZADA. NFC-e nao tem carta de correcao.
 *  - Prazo usual: ate 30 dias (720 horas) apos a autorizacao.
 *  - Ate 20 cartas por nota. Cada carta nova SUBSTITUI a anterior: o texto deve trazer TODAS as correcoes.
 *  - NAO pode corrigir: valores, impostos, quantidade, preco, base de calculo, aliquota,
 *    dados que mudem o remetente/destinatario, data de emissao ou de saida.
 *  - Grava o XML (procEventoNFe) em PASTA_NFCE/CNPJ/xml/CHAVE-cce-NN.xml (guardar 5 anos),
 *    o DACCe em PDF em PASTA_NFCE/CNPJ/CCE_CHAVE_NN.pdf e o historico na tabela nota_carta_correcao.
 * ============================================================================
 */
public class CartaCorrecaoService {

    public static final int MIN_CARACTERES = 15;
    public static final int MAX_CARACTERES = 1000;
    public static final int MAX_CARTAS = 20;
    /** Prazo usual: 30 dias apos a autorizacao. */
    public static final long PRAZO_MINUTOS = 30L * 24 * 60;

    private final SefazNfeClient sefaz = new SefazNfeClient();

    public static class Carta {
        public int id;
        public String chave = "", modelo = "55", protocolo = "", cStat = "", motivo = "", correcao = "", usuario = "", admin = "";
        public int serie, numero, sequencia;
        public Timestamp data;
        public String caminhoXml = "", caminhoPdf = "";
    }

    public static class Resultado {
        public boolean registrada;
        public int sequencia;
        public String cStat = "", motivo = "", protocolo = "";
        public File xml, pdf;
        public final List<String> avisos = new ArrayList<>();
    }

    // =====================================================================
    // ESTRUTURA
    // =====================================================================
    private static volatile boolean estruturaOk;

    static void garantirEstrutura(Connection c) throws Exception {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS nota_carta_correcao ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, CHAVE CHAR(44) NOT NULL, MODELO CHAR(2) NOT NULL DEFAULT '55',"
                    + " SERIE INT NULL, NUMERO INT NULL, SEQUENCIA INT NOT NULL, CORRECAO TEXT NOT NULL,"
                    + " PROTOCOLO VARCHAR(20) NULL, CSTAT VARCHAR(5) NULL, MOTIVO VARCHAR(255) NULL,"
                    + " ADMIN VARCHAR(60) NULL, USUARIO VARCHAR(60) NULL, CAMINHO_XML VARCHAR(300) NULL, CAMINHO_PDF VARCHAR(300) NULL,"
                    + " DATA DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE KEY uk_cce_chave_seq (CHAVE, SEQUENCIA), INDEX idx_cce_data (DATA))");
        }
        estruturaOk = true;
    }

    // =====================================================================
    // CONSULTAS
    // =====================================================================
    /** Cartas ja registradas para a nota (mais recente primeiro). */
    public List<Carta> cartasDaNota(String chave) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE CHAVE = ? ORDER BY SEQUENCIA DESC")) {
                ps.setString(1, chave);
                return ler(ps);
            }
        }
    }

    /** Historico do periodo (aba "Cartas emitidas"). */
    public List<Carta> historico(Date inicio, Date fim) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement(SELECT
                    + " WHERE DATA >= ? AND DATA < DATE_ADD(?, INTERVAL 1 DAY) ORDER BY DATA DESC LIMIT 1000")) {
                ps.setDate(1, new java.sql.Date(inicio.getTime()));
                ps.setDate(2, new java.sql.Date(fim.getTime()));
                return ler(ps);
            }
        }
    }

    private static final String SELECT = "SELECT ID, CHAVE, MODELO, SERIE, NUMERO, SEQUENCIA, CORRECAO, PROTOCOLO, CSTAT, MOTIVO,"
            + " ADMIN, USUARIO, CAMINHO_XML, CAMINHO_PDF, DATA FROM nota_carta_correcao";

    private static List<Carta> ler(PreparedStatement ps) throws Exception {
        List<Carta> l = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Carta k = new Carta();
                k.id = rs.getInt("ID");
                k.chave = nv(rs.getString("CHAVE"));
                k.modelo = nv(rs.getString("MODELO"));
                k.serie = rs.getInt("SERIE");
                k.numero = rs.getInt("NUMERO");
                k.sequencia = rs.getInt("SEQUENCIA");
                k.correcao = nv(rs.getString("CORRECAO"));
                k.protocolo = nv(rs.getString("PROTOCOLO"));
                k.cStat = nv(rs.getString("CSTAT"));
                k.motivo = nv(rs.getString("MOTIVO"));
                k.admin = nv(rs.getString("ADMIN"));
                k.usuario = nv(rs.getString("USUARIO"));
                k.caminhoXml = nv(rs.getString("CAMINHO_XML"));
                k.caminhoPdf = nv(rs.getString("CAMINHO_PDF"));
                k.data = util.DataBanco.ler(rs, "DATA");
                l.add(k);
            }
        }
        return l;
    }

    // =====================================================================
    // ENVIO
    // =====================================================================
    /** Texto como vai para a SEFAZ (espacos/quebras de linha normalizados). */
    public static String limparTexto(String s) {
        return fiscal.sefaz.NfeXml.limpar(s, MAX_CARACTERES + 50);
    }

    /**
     * Envia a CC-e. A sequencia e a proxima do banco; se a SEFAZ responder que ela ja existe (573 -
     * carta emitida por outro sistema), tenta as seguintes.
     */
    public Resultado enviar(CancelamentoNotaService.Nota n, String correcao, String admin, String usuario) throws Exception {
        String texto = limparTexto(correcao);
        if (texto.length() < MIN_CARACTERES) throw new Exception("A correção precisa ter pelo menos " + MIN_CARACTERES + " caracteres.");
        if (texto.length() > MAX_CARACTERES) throw new Exception("A correção pode ter no máximo " + MAX_CARACTERES + " caracteres (tem " + texto.length() + ").");
        if (n == null || !"55".equals(n.modelo)) throw new Exception("Carta de Correção só existe para NF-e (modelo 55).");
        if (!n.autorizada()) throw new Exception("A nota precisa estar AUTORIZADA (situação atual: " + n.status + ").");
        if (n.chave == null || !n.chave.matches("\\d{44}")) throw new Exception("A nota não tem chave de acesso válida.");
        ConfigFiscal.carregar();

        int seq = 1;
        for (Carta k : cartasDaNota(n.chave)) seq = Math.max(seq, k.sequencia + 1);

        Resultado res = new Resultado();
        SefazNfeClient.ResultadoEvento ev = null;
        for (int tentativa = 0; tentativa < 3; tentativa++) {
            if (seq > MAX_CARTAS) throw new Exception("A nota já tem " + MAX_CARTAS + " cartas de correção (limite da SEFAZ).");
            ev = sefaz.cartaCorrecao(n.chave, seq, texto);
            if (!"573".equals(ev.cStat)) break;          // 573 = duplicidade de evento: essa sequencia ja existe na SEFAZ
            res.avisos.add("A sequência " + seq + " já existia na SEFAZ (carta emitida fora deste sistema). Usada a próxima.");
            seq++;
        }
        res.sequencia = seq;
        res.cStat = ev.cStat;
        res.motivo = ev.motivo;
        res.protocolo = ev.protocolo;
        if (!ev.sucesso) return res;
        res.registrada = true;

        Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
        String sufixo = String.format("%02d", seq);
        try {
            Path px = pasta.resolve("xml");
            Files.createDirectories(px);
            Path arq = px.resolve(n.chave + "-cce-" + sufixo + ".xml");
            Files.write(arq, ev.xml.getBytes(StandardCharsets.UTF_8));
            res.xml = arq.toFile();
            XmlMensal.gravar(n.chave, n.chave + "-cce-" + sufixo + ".xml", ev.xml);
        } catch (Exception e) {
            res.avisos.add("A carta foi registrada na SEFAZ, mas o XML não foi gravado: " + e.getMessage());
        }
        try {
            Files.createDirectories(pasta);
            res.pdf = DaccePdf.gerar(ev.xml, n, pasta.resolve("CCE_" + n.chave + "_" + sufixo + ".pdf").toFile());
        } catch (Exception e) {
            res.avisos.add("A carta foi registrada, mas o PDF (DACCe) não foi gerado: " + e.getMessage());
        }

        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO nota_carta_correcao (CHAVE, MODELO, SERIE, NUMERO, SEQUENCIA,"
                    + " CORRECAO, PROTOCOLO, CSTAT, MOTIVO, ADMIN, USUARIO, CAMINHO_XML, CAMINHO_PDF) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)"
                    + " ON DUPLICATE KEY UPDATE CORRECAO=VALUES(CORRECAO), PROTOCOLO=VALUES(PROTOCOLO), CSTAT=VALUES(CSTAT),"
                    + " MOTIVO=VALUES(MOTIVO), CAMINHO_XML=VALUES(CAMINHO_XML), CAMINHO_PDF=VALUES(CAMINHO_PDF)")) {
                ps.setString(1, n.chave);
                ps.setString(2, "55");
                ps.setInt(3, n.serie);
                ps.setInt(4, n.numero);
                ps.setInt(5, seq);
                ps.setString(6, texto);
                ps.setString(7, ev.protocolo);
                ps.setString(8, ev.cStat);
                ps.setString(9, corta(ev.motivo, 255));
                ps.setString(10, corta(admin, 60));
                ps.setString(11, corta(usuario, 60));
                ps.setString(12, res.xml == null ? null : res.xml.getAbsolutePath());
                ps.setString(13, res.pdf == null ? null : res.pdf.getAbsolutePath());
                ps.executeUpdate();
            }
        } catch (Exception e) {
            res.avisos.add("A carta foi registrada na SEFAZ (protocolo " + ev.protocolo + "), mas não foi gravada no banco: "
                    + e.getMessage());
        }
        return res;
    }

    /** PDF da carta: usa o salvo ou gera de novo pelo XML. */
    public File pdfDaCarta(Carta k, CancelamentoNotaService.Nota n) throws Exception {
        if (!k.caminhoPdf.isEmpty() && new File(k.caminhoPdf).isFile()) return new File(k.caminhoPdf);
        if (k.caminhoXml.isEmpty() || !new File(k.caminhoXml).isFile()) {
            throw new Exception("O XML desta carta não está neste computador (" + k.caminhoXml + ").");
        }
        ConfigFiscal.carregar();
        String xml = new String(Files.readAllBytes(Paths.get(k.caminhoXml)), StandardCharsets.UTF_8);
        File destino = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE,
                "CCE_" + k.chave + "_" + String.format("%02d", k.sequencia) + ".pdf").toFile();
        destino.getParentFile().mkdirs();
        return DaccePdf.gerar(xml, n, destino);
    }

    private static String nv(String s) { return s == null ? "" : s; }

    private static String corta(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
