package integracao;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1.19.0: equipamentos controlados (Controle de Comodato: chopeiras, barris, cilindros...) para o Painel de Gestão.
 * Manda a foto completa das unidades desta loja (situação, cliente e endereço do cliente) só quando algo mudou
 * (hash no int_config). Na nuvem a lista da loja é trocada inteira; o endereço vira ponto no mapa lá.
 * Só leitura aqui: não muda nada no Controle de Comodato.
 */
final class EquipamentosIntegracao {

    static final String HASH = "HASH_EQUIPAMENTOS_NUVEM";

    private EquipamentosIntegracao() { }

    /** Uma linha para o relatório do agente, ou null quando nada mudou / loja sem equipamentos. Nunca lança erro. */
    static String sincronizar(IntegracaoService svc) {
        try {
            List<Unidade> unidades;
            try {
                unidades = new EquipamentoRepository("INTEGRACAO").listar(null, null, null);
            } catch (Exception semTabela) {
                return null;   // loja sem o Controle de Comodato
            }
            Map<String, String[]> enderecos = enderecos(svc.local());
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            List<Object> lista = new ArrayList<>();
            for (Unidade u : unidades) {
                if (u.semUnidade()) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", u.id);
                m.put("codigo", t(u.codigoProduto));
                m.put("descricao", t(u.descricao));
                m.put("identificacao", t(u.identificacao));
                m.put("placa", t(u.placaAtivo));
                m.put("status", t(u.status));
                m.put("emprestado", u.emprestado() ? t(u.proprietario) : "");
                boolean noCliente = u.comCliente();
                m.put("cliente", noCliente ? t(u.clienteNome) : u.noFornecedor() ? t(u.fornecedorNome) : "");
                java.sql.Timestamp desde = u.noFornecedor() ? u.dataFornecedor : u.dataSaida;
                m.put("desde", desde == null || u.disponivel() ? "" : fmt.format(desde));
                m.put("pedido", noCliente ? t(u.pedido) : "");
                m.put("retirada", noCliente && u.dataRetirada != null ? u.dataRetirada.toString() : "");
                String[] e = null;
                if (noCliente) {
                    if (u.clienteId != null) e = enderecos.get("id:" + u.clienteId.trim());
                    if (e == null && u.clienteNome != null) e = enderecos.get("nome:" + u.clienteNome.trim().toUpperCase());
                }
                m.put("endereco", e == null ? "" : e[0]);
                m.put("bairro", e == null ? "" : e[1]);
                m.put("cidade", e == null ? "" : e[2]);
                m.put("uf", e == null ? "" : e[3]);
                m.put("cep", e == null ? "" : e[4]);
                m.put("telefone", e == null ? "" : e[5]);
                lista.add(m);
            }
            if (lista.isEmpty() && svc.local().config(HASH) == null) return null;
            String hash = sha1(lista.toString());
            if (hash.equals(svc.local().config(HASH))) return null;
            svc.integrador().enviarEquipamentos(lista);
            svc.local().gravarConfig(HASH, hash);
            return "Equipamentos controlados enviados para o Painel: " + lista.size() + " unidade(s).";
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (m.contains("desconhecida")) return null;   // servidor antigo: sem a tela de equipamentos
            return "ERRO nos equipamentos: " + m.replace('\n', ' ');
        }
    }

    /**
     * "id:N" e "nome:NOME" -> {endereço, bairro, cidade, UF, CEP, telefone} dos clientes que estão com equipamento.
     * Procura pelo código do cliente gravado na unidade e, se não achar, pelo nome (unidades antigas / outro cadastro).
     */
    private static Map<String, String[]> enderecos(RepositorioFilial local) {
        Map<String, String[]> r = new HashMap<>();
        try (Connection c = local.conexao()) {
            Set<String> col = RepositorioFilial.colunas(c, "cadastro");
            String comp = col.contains("complemento") ? "complemento" : "NULL";
            String campos = "SELECT id, nome, endereco, " + comp + ", bairro, cidade, estado, cep, telefone FROM cadastro ";
            String[] filtros = {
                    "WHERE CAST(id AS CHAR) IN (SELECT cliente_id FROM equipamento_unidade WHERE status = 'EM_CLIENTE' AND cliente_id IS NOT NULL)",
                    "WHERE UPPER(TRIM(nome)) IN (SELECT UPPER(TRIM(cliente_nome)) FROM equipamento_unidade WHERE status = 'EM_CLIENTE' AND cliente_nome IS NOT NULL) "
                            + "ORDER BY id"};
            for (int f = 0; f < filtros.length; f++) {
                try (PreparedStatement ps = c.prepareStatement(campos + filtros[f]); ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String end = t(rs.getString(3)), cpl = t(rs.getString(4));
                        String[] v = {cpl.isEmpty() ? end : end + " - " + cpl, t(rs.getString(5)), t(rs.getString(6)),
                                t(rs.getString(7)), t(rs.getString(8)), t(rs.getString(9))};
                        if (f == 0) r.put("id:" + t(rs.getString(1)), v);
                        else r.putIfAbsent("nome:" + t(rs.getString(2)).toUpperCase(), v);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[Integracao] endereços dos equipamentos: " + e.getMessage());
        }
        return r;
    }

    private static String t(String s) { return s == null ? "" : s.trim(); }

    private static String sha1(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
