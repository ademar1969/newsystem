package integracao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 1.36.0 - PEDIDO DE CHOPP À KREMER PELA INTERNET.
 *  A loja monta o pedido (chopp por tamanho de barril, cascos vazios que vai levar e quem vai retirar); ele é gravado
 *  aqui e mandado à nuvem Aplica Digital com a chave desta loja. A fábrica (programa KremerPatri) puxa da nuvem em até
 *  30 s e devolve a situação (recebido, chegou, descarregando, liberado p/ faturamento...).
 *  Sem internet o pedido fica gravado como "não enviado" e vai no botão Reenviar: o mesmo código (uuid) nunca duplica.
 */
public class KremerPedidoRepository {

    public static final String[] CHOPPS = {"Chopp Pilsen", "Chopp com Vinho"};
    public static final int[] LITROS = {50, 30, 20, 10, 5};
    public static final String[] RETIRADA = {"DONO", "MOTORISTA", "TRANSPORTADORA"};

    private final String usuario;
    private final Conexoes equip = new Conexoes();

    /** Conexão com o banco da loja, com as tabelas do estoque garantidas (cria kremer_pedido_nuvem se faltar). */
    private static final class Conexoes {
        Connection conexao() throws SQLException {
            Connection c = util.Conexao.getConexao();
            try { estoque.TabelasEstoque.garantir(c); } catch (SQLException e) { c.close(); throw e; }
            return c;
        }
    }

    public KremerPedidoRepository(String usuario) {
        this.usuario = usuario == null ? "" : usuario;
    }

    /** Linha de chopp: produto, litros do barril, quantidade. */
    public static class Chopp {
        public final String produto;
        public final int litros, qtd;
        public Chopp(String produto, int litros, int qtd) { this.produto = produto; this.litros = litros; this.qtd = qtd; }
    }

    public static class Pedido {
        public String uuid, resumo, retirada, situacao, numeroFabrica, detalhe;
        public Timestamp data, atualizado;
        public boolean enviado;
    }

    /** Situação em palavras para a tela. */
    public static String texto(String situacao) {
        if (situacao == null) return "";
        switch (situacao) {
            case "NAO_ENVIADO": return "NÃO ENVIADO (sem internet?) - use Reenviar";
            case "ENVIADO": return "ENVIADO - aguardando a fábrica";
            case "RECEBIDO_FABRICA": return "RECEBIDO NA FÁBRICA";
            case "CHEGOU": return "CHEGOU NA FÁBRICA";
            case "EM_DESCARGA": return "DESCARREGANDO";
            case "LIBERADO_FATURAMENTO": return "LIBERADO P/ FATURAMENTO";
            case "FATURADO": return "FATURADO";
            case "CANCELADO": return "CANCELADO";
            default: return situacao;
        }
    }

    // ------------------------------------------------------------------ gravar e enviar

    /** Confere o pedido antes de gravar; null = tudo certo. */
    public static String validar(List<Chopp> chopp, Map<Integer, Integer> cascos, String tipo, String nome, String rg, String placa, String transp) {
        int total = 0, cas = 0;
        for (Chopp c : chopp) total += Math.max(0, c.qtd);
        for (Integer q : cascos.values()) cas += q == null ? 0 : Math.max(0, q);
        if (total == 0 && cas == 0) return "Informe o chopp pedido ou os cascos que vão.";
        if (nome == null || nome.trim().isEmpty()) return "Informe o nome de quem vai retirar.";
        if (!"DONO".equals(tipo) && (rg == null || rg.trim().isEmpty())) return "Informe o RG de quem vai retirar (fica no documento da fábrica).";
        if ("TRANSPORTADORA".equals(tipo) && (transp == null || transp.trim().isEmpty())) return "Informe a transportadora.";
        String pl = placa == null ? "" : placa.replaceAll("[^A-Za-z0-9]", "");
        if (!pl.isEmpty() && pl.length() != 7) return "Placa inválida (7 caracteres, ex.: ABC1D23). Deixe em branco se não tiver.";
        return null;
    }

    /** Grava o pedido nesta loja e tenta mandar à nuvem. Devolve o pedido (enviado ou não). */
    public Pedido gravarEEnviar(List<Chopp> chopp, Map<Integer, Integer> cascos, String tipo, String nome, String rg, String placa,
                                String transp, String obs) throws Exception {
        String erro = validar(chopp, cascos, tipo, nome, rg, placa, transp);
        if (erro != null) throw new IllegalArgumentException(erro);
        String uuid = UUID.randomUUID().toString();
        List<Object> lc = new ArrayList<>();
        StringBuilder resumo = new StringBuilder();
        for (Chopp c : chopp) {
            if (c.qtd <= 0) continue;
            lc.add(JsonInt.obj("produto", c.produto, "litros", c.litros, "qtd", c.qtd));
            if (resumo.length() > 0) resumo.append("; ");
            resumo.append(c.qtd).append(" x ").append(c.litros).append(" L ").append(c.produto);
        }
        List<Object> lk = new ArrayList<>();
        StringBuilder rc = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : cascos.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            lk.add(JsonInt.obj("litros", e.getKey(), "qtd", e.getValue()));
            if (rc.length() > 0) rc.append(", ");
            rc.append(e.getValue()).append(" x ").append(e.getKey()).append(" L");
        }
        if (rc.length() > 0) resumo.append(resumo.length() > 0 ? " | " : "").append("Cascos: ").append(rc);
        String pl = placa == null ? "" : placa.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        Map<String, Object> ret = JsonInt.obj("tipo", tipo, "nome", nome.trim(), "rg", rg == null ? "" : rg.trim(), "placa", pl,
                "transportadora", transp == null ? "" : transp.trim());
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("chopp", lc);
        dados.put("cascos", lk);
        dados.put("retirada", ret);
        dados.put("obs", obs == null ? "" : obs.trim());
        dados.put("usuario", usuario);
        String retirada = tipo + ": " + nome.trim() + (rg == null || rg.trim().isEmpty() ? "" : " RG " + rg.trim())
                + (pl.isEmpty() ? "" : " placa " + pl) + (transp == null || transp.trim().isEmpty() ? "" : " - " + transp.trim());
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO kremer_pedido_nuvem (uuid, data, usuario, resumo, retirada, dados) VALUES (?, NOW(), ?, ?, ?, ?)")) {
            ps.setString(1, uuid);
            ps.setString(2, usuario);
            ps.setString(3, corta(resumo.toString(), 400));
            ps.setString(4, corta(retirada, 200));
            ps.setString(5, JsonInt.escrever(dados));
            ps.executeUpdate();
        }
        enviar(uuid);
        return carregar(uuid);
    }

    /** Manda (ou reenvia) o pedido à nuvem. Erro de internet fica gravado em "detalhe" e o pedido fica NÃO ENVIADO. */
    public void enviar(String uuid) throws Exception {
        String dados;
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement("SELECT dados FROM kremer_pedido_nuvem WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Pedido não encontrado.");
                dados = rs.getString(1);
            }
        }
        Map<String, Object> d = JsonInt.lerObjeto(dados);
        String nomeLoja = integracao.ConfigIntegracao.FILIAL_NOME;
        try {
            Map<String, Object> r = JsonInt.mapa(new RepositorioIntegrador().kremer("pedido/enviar",
                    JsonInt.obj("uuid", uuid, "nome_loja", nomeLoja == null || nomeLoja.isEmpty() ? null : nomeLoja, "dados", d)));
            gravarSituacao(uuid, true, r);
        } catch (Exception e) {
            atualizar(uuid, false, null, null, "Não enviado: " + e.getMessage());
            throw e;
        }
    }

    /** Pergunta à nuvem a situação dos pedidos ainda não concluídos. Devolve quantos mudaram. */
    public int atualizarSituacoes() throws Exception {
        List<String> uuids = new ArrayList<>();
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT uuid FROM kremer_pedido_nuvem WHERE enviado = 1 AND situacao NOT IN ('FATURADO','CANCELADO') "
                        + "AND data >= NOW() - INTERVAL 60 DAY ORDER BY data DESC LIMIT 100")) {
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) uuids.add(rs.getString(1)); }
        }
        int n = 0;
        RepositorioIntegrador integ = new RepositorioIntegrador();
        for (String u : uuids) {
            Pedido antes = carregar(u);
            Map<String, Object> r = JsonInt.mapa(integ.kremer("pedido/situacao", JsonInt.obj("uuid", u)));
            gravarSituacao(u, true, r);
            Pedido depois = carregar(u);
            if (antes != null && depois != null && !depois.situacao.equals(antes.situacao)) n++;
        }
        return n;
    }

    private void gravarSituacao(String uuid, boolean enviado, Map<String, Object> r) throws SQLException {
        String sit = JsonInt.str(r, "situacao", "ENVIADO");
        String detalhe = null, numero = null;
        List<Map<String, Object>> ev = JsonInt.objetos(r.get("eventos"));
        if (!ev.isEmpty()) {
            Map<String, Object> ult = ev.get(ev.size() - 1);
            detalhe = JsonInt.str(ult, "descricao", "") + " (" + JsonInt.str(ult, "em", "") + ")";
            numero = JsonInt.str(JsonInt.mapa(ult.get("dados")), "numero", null);
        }
        if (numero == null && r.get("id_pedido_fabrica") != null) numero = String.format("P%06d", JsonInt.inteiro(r, "id_pedido_fabrica", 0));
        atualizar(uuid, enviado, sit, numero, detalhe);
    }

    private void atualizar(String uuid, boolean enviado, String sit, String numero, String detalhe) throws SQLException {
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE kremer_pedido_nuvem SET enviado = GREATEST(enviado, ?), situacao = COALESCE(?, situacao), "
                        + "numero_fabrica = COALESCE(?, numero_fabrica), detalhe = ?, atualizado = NOW() WHERE uuid = ?")) {
            ps.setInt(1, enviado ? 1 : 0);
            ps.setString(2, sit);
            ps.setString(3, numero);
            ps.setString(4, corta(detalhe, 400));
            ps.setString(5, uuid);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ consultas

    public List<Pedido> listar(int limite) throws SQLException {
        List<Pedido> l = new ArrayList<>();
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM kremer_pedido_nuvem ORDER BY data DESC LIMIT ?")) {
            ps.setInt(1, limite);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) l.add(ler(rs)); }
        }
        return l;
    }

    public Pedido carregar(String uuid) throws SQLException {
        try (Connection c = equip.conexao(); PreparedStatement ps = c.prepareStatement("SELECT * FROM kremer_pedido_nuvem WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? ler(rs) : null; }
        }
    }

    private static Pedido ler(ResultSet rs) throws SQLException {
        Pedido p = new Pedido();
        p.uuid = rs.getString("uuid");
        p.data = rs.getTimestamp("data");
        p.resumo = rs.getString("resumo");
        p.retirada = rs.getString("retirada");
        p.enviado = rs.getBoolean("enviado");
        p.situacao = rs.getString("situacao");
        p.numeroFabrica = rs.getString("numero_fabrica");
        p.detalhe = rs.getString("detalhe");
        p.atualizado = rs.getTimestamp("atualizado");
        return p;
    }

    private static String corta(String s, int max) { return s == null || s.length() <= max ? s : s.substring(0, max); }
}
