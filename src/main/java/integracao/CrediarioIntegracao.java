package integracao;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.37.0: CREDIÁRIO para o Painel de Gestão (tela Crediário) - SÓ CONSULTA.
 * <p>
 * O crediário da loja é a conta corrente do cliente (crediario_movimento: DEBITO = compra no crediário,
 * CREDITO = pagamento). Não existem parcelas nem vencimento, então aqui cada compra vira um "título":
 * os pagamentos abatem primeiro as compras mais antigas e o que sobra de cada compra é o valor em aberto.
 * <p>
 * Vai para a nuvem só a lista das COMPRAS EM ABERTO dos clientes devedores (cliente, CPF/CNPJ, telefone, pedido,
 * data, valor da compra e quanto falta). Venda à vista lançada na ficha (DEBITO "A VISTA" + CREDITO "A VISTA ...")
 * não é crediário e fica de fora. A lista é mandada inteira só quando muda (hash no int_config) e na nuvem troca
 * a anterior desta loja. Nada é alterado no crediário.
 */
final class CrediarioIntegracao {

    static final String HASH = "HASH_CREDIARIO_NUVEM";
    private static final int MAXIMO = 50000;

    private CrediarioIntegracao() { }

    /** Uma compra em aberto (depois de abater os pagamentos). */
    static final class Aberto {
        int idMovimento, idCliente;
        String doc = "", nome = "", telefone = "";
        long venda;
        Timestamp data;
        BigDecimal valor = BigDecimal.ZERO, aberto = BigDecimal.ZERO;
    }

    /** Uma linha para o relatório do agente, ou null quando nada mudou / loja sem crediário. Nunca lança erro. */
    static String sincronizar(IntegracaoService svc) {
        try {
            List<Aberto> abertos;
            try (Connection c = svc.local().conexao()) {
                if (RepositorioFilial.colunas(c, "crediario_movimento").isEmpty()) return null;   // loja sem crediário
                abertos = comprasEmAberto(c);
            }
            if (abertos.size() > MAXIMO) abertos = abertos.subList(0, MAXIMO);
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            List<Object> lista = new ArrayList<>();
            for (Aberto a : abertos) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("mov", a.idMovimento);
                m.put("cliente", a.idCliente);
                m.put("doc", a.doc);
                m.put("nome", a.nome);
                m.put("telefone", a.telefone);
                m.put("venda", a.venda);
                m.put("data", a.data == null ? "" : f.format(a.data));
                m.put("valor", a.valor);
                m.put("aberto", a.aberto);
                lista.add(m);
            }
            String antigo = svc.local().config(HASH);
            if (lista.isEmpty() && antigo == null) return null;
            String hash = sha1(JsonInt.escrever(lista));
            if (hash.equals(antigo)) return null;
            svc.integrador().enviarCrediario(lista);
            svc.local().gravarConfig(HASH, hash);
            return "Crediário enviado para o Painel: " + lista.size() + " compra(s) em aberto.";
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (m.contains("desconhecida")) return null;   // Painel antigo (antes da 1.18.0): sem a tela Crediário
            return "ERRO no crediário: " + m.replace('\n', ' ');
        }
    }

    /**
     * Compras em aberto de todos os clientes, da mais antiga para a mais nova dentro de cada cliente.
     * Pagamento feito antes da compra (saldo a favor) também abate as compras seguintes.
     */
    static List<Aberto> comprasEmAberto(Connection c) throws Exception {
        String sql = "SELECT m.id_movimento, m.id_cliente, m.id_venda, UPPER(m.tipo_transacao) AS tipo, m.valor, "
                + "UPPER(TRIM(COALESCE(m.forma_pagamento,''))) AS forma, m.data_movimento, "
                + "COALESCE(c.cpf_cnpj,'') AS doc, COALESCE(c.nome,'') AS nome, COALESCE(c.telefone,'') AS telefone "
                + "FROM crediario_movimento m LEFT JOIN cadastro c ON c.id = m.id_cliente "
                + "ORDER BY m.id_cliente, m.data_movimento, m.id_movimento";
        List<Aberto> r = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            int clienteAtual = Integer.MIN_VALUE;
            Deque<Aberto> fila = new ArrayDeque<>();
            BigDecimal aFavor = BigDecimal.ZERO;
            while (rs.next()) {
                int cli = rs.getInt("id_cliente");
                if (cli != clienteAtual) {
                    r.addAll(fila);
                    fila.clear();
                    aFavor = BigDecimal.ZERO;
                    clienteAtual = cli;
                }
                String tipo = nv(rs.getString("tipo")), forma = nv(rs.getString("forma"));
                long venda = rs.getLong("id_venda");
                BigDecimal valor = rs.getBigDecimal("valor");
                if (valor == null || valor.signum() <= 0) continue;
                // venda à vista registrada na ficha: débito e crédito do mesmo pedido, não é crediário
                if (venda > 0 && forma.startsWith("A VISTA")) continue;
                if ("DEBITO".equals(tipo)) {
                    Aberto a = new Aberto();
                    a.idMovimento = rs.getInt("id_movimento");
                    a.idCliente = cli;
                    a.doc = nv(rs.getString("doc")).replaceAll("\\D", "");
                    a.nome = nv(rs.getString("nome"));
                    a.telefone = nv(rs.getString("telefone"));
                    a.venda = venda;
                    a.data = util.DataBanco.ler(rs, "data_movimento");
                    a.valor = valor;
                    a.aberto = valor;
                    if (aFavor.signum() > 0) {
                        BigDecimal usa = aFavor.min(a.aberto);
                        a.aberto = a.aberto.subtract(usa);
                        aFavor = aFavor.subtract(usa);
                    }
                    if (a.aberto.signum() > 0) fila.addLast(a);
                } else if ("CREDITO".equals(tipo)) {
                    BigDecimal resta = valor;
                    while (resta.signum() > 0 && !fila.isEmpty()) {
                        Aberto a = fila.peekFirst();
                        BigDecimal usa = resta.min(a.aberto);
                        a.aberto = a.aberto.subtract(usa);
                        resta = resta.subtract(usa);
                        if (a.aberto.signum() <= 0) fila.removeFirst();
                    }
                    aFavor = aFavor.add(resta);
                }
            }
            r.addAll(fila);
        }
        return r;
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private static String sha1(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
