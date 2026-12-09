package relatoriovendas;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * 1.31.0: dados do Relatorio de Fechamento de Caixa de um dia (tabela vendas) para o {@link FechamentoCaixaPdf}.
 *
 *  - vendas do dia = vendas.data_venda no dia; canceladas (vendas.status CANCELADO) ficam fora dos totais;
 *  - crediario = eh_crediario = 1 ou forma com CREDIARIO (mesma regra do Resumo de Vendas Diarias);
 *  - caixa = vendas.id_caixa; sem caixa = App de Vendas (usuario "APP:fulano");
 *  - ocorrencias = pedidos do dia cancelados (pedido_cancelamento: hora, autorizacao, motivo) e cancelamentos
 *    feitos no dia de vendas de outros dias;
 *  - NF-e modelo 55 do dia autorizadas = nfce_notas.
 *
 * Datas no MySQL estao em hora local e a conexao usa serverTimezone=UTC: le e filtra com LocalDateTime.
 */
public final class FechamentoCaixaRepository {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final String APP = "App de vendas (sem caixa)";

    private FechamentoCaixaRepository() { }

    /** PDF do dia em memoria (App de Vendas). */
    public static byte[] pdf(LocalDate dia, String usuario) throws Exception {
        return FechamentoCaixaPdf.gerar(carregar(dia, usuario));
    }

    /** PDF do dia na pasta PASTA_NFCE\relatorios (tela do sistema). */
    public static File gravar(FechamentoCaixaPdf.Dados d) throws Exception {
        byte[] b = FechamentoCaixaPdf.gerar(d);
        LocalDate dia = d.data;
        String pastaBase = System.getProperty("user.home");
        try {
            fiscal.ConfigFiscal.carregar();
            if (!RelatorioTabela.nv(fiscal.ConfigFiscal.PASTA_NFCE).isEmpty()) pastaBase = fiscal.ConfigFiscal.PASTA_NFCE;
        } catch (Throwable ignorado) { }
        File pasta = new File(pastaBase, "relatorios");
        if (!pasta.isDirectory() && !pasta.mkdirs()) pasta = new File(System.getProperty("java.io.tmpdir"));
        File destino = new File(pasta, "fechamento-caixa-" + dia + "_"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss")) + ".pdf");
        try (FileOutputStream out = new FileOutputStream(destino)) {
            out.write(b);
        }
        return destino;
    }

    public static FechamentoCaixaPdf.Dados carregar(LocalDate dia, String usuario) throws Exception {
        FechamentoCaixaPdf.Dados d = new FechamentoCaixaPdf.Dados();
        d.data = dia;
        d.emissao = LocalDateTime.now();
        d.sistema = "NewSystem";
        d.usuario = usuario == null ? "" : usuario.trim();
        LocalDateTime ini = dia.atStartOfDay(), fim = dia.plusDays(1).atStartOfDay();

        try (Connection c = util.Conexao.getConexao()) {
            boolean temStatus = cancelamento.CancelamentoRepository.garantirEstruturaSilencioso(c) || coluna(c, "vendas", "status");
            boolean temEhCred = coluna(c, "vendas", "eh_crediario");
            d.empresa = empresa(c);

            // ---- vendas do dia (todas; as canceladas viram ocorrencia)
            List<Object[]> canceladas = new ArrayList<>();   // {id, dataHora, cliente, valor, forma, grupo/origem, idCliente}
            String sql = "SELECT id, data_venda, valor_total, forma_pagamento, id_caixa, usuario, nome_cliente, id_cliente"
                    + (temEhCred ? ", eh_crediario" : "") + (temStatus ? ", status" : "")
                    + " FROM vendas WHERE data_venda >= ? AND data_venda < ? ORDER BY data_venda, id";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setObject(1, ini);
                ps.setObject(2, fim);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        FechamentoCaixaPdf.Venda v = new FechamentoCaixaPdf.Venda();
                        v.pedido = rs.getLong("id");
                        v.dataHora = rs.getObject("data_venda", LocalDateTime.class);
                        v.valor = nz(rs.getBigDecimal("valor_total"));
                        v.forma = nv(rs.getString("forma_pagamento"));
                        v.crediario = temEhCred && rs.getInt("eh_crediario") == 1;
                        String u = nv(rs.getString("usuario"));
                        boolean app = u.toUpperCase(Locale.ROOT).startsWith("APP:");
                        v.vendedor = app ? u.substring(4) : u;
                        v.cliente = nv(rs.getString("nome_cliente"));
                        if (v.cliente.isEmpty()) v.cliente = "Consumidor";
                        int caixa = rs.getInt("id_caixa");
                        if (rs.wasNull() || caixa <= 0) {
                            v.grupo = APP;
                            v.grupoOrdem = Integer.MAX_VALUE;
                            v.origem = app ? "App" : "Sem caixa";
                        } else {
                            v.grupo = "Caixa " + caixa;
                            v.grupoOrdem = caixa;
                            v.gaveta = true;
                            v.origem = v.grupo;
                        }
                        String st = temStatus ? nv(rs.getString("status")).toUpperCase(Locale.ROOT) : "";
                        if (st.contains("CANCEL")) {
                            canceladas.add(new Object[]{v, rs.getInt("id_cliente"), app});
                            d.canceladosQtd++;
                            d.canceladosValor = d.canceladosValor.add(v.valor);
                        } else {
                            d.vendas.add(v);
                        }
                    }
                }
            }

            // ---- ocorrencias: pedidos do dia cancelados
            for (Object[] o : canceladas) {
                FechamentoCaixaPdf.Venda v = (FechamentoCaixaPdf.Venda) o[0];
                d.ocorrencias.add(ocorrencia(c, d, v, (Integer) o[1], (Boolean) o[2], false));
            }
            // ---- cancelamentos feitos no dia de vendas de outros dias
            try (PreparedStatement ps = c.prepareStatement("SELECT venda_id, data_venda, nome_cliente, valor_total, forma_pagamento, eh_crediario "
                    + "FROM pedido_cancelamento WHERE data_cancelamento >= ? AND data_cancelamento < ? "
                    + "AND (data_venda IS NULL OR data_venda < ? OR data_venda >= ?) ORDER BY data_cancelamento")) {
                ps.setObject(1, ini);
                ps.setObject(2, fim);
                ps.setObject(3, ini);
                ps.setObject(4, fim);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        FechamentoCaixaPdf.Venda v = new FechamentoCaixaPdf.Venda();
                        v.pedido = rs.getLong("venda_id");
                        v.dataHora = rs.getObject("data_venda", LocalDateTime.class);
                        v.cliente = nv(rs.getString("nome_cliente"));
                        v.valor = nz(rs.getBigDecimal("valor_total"));
                        v.forma = nv(rs.getString("forma_pagamento"));
                        v.crediario = rs.getInt("eh_crediario") == 1;
                        d.ocorrencias.add(ocorrencia(c, d, v, 0, false, true));
                    }
                }
            } catch (Exception semTabela) { /* base sem o modulo de cancelamento */ }

            // ---- NF-e modelo 55 autorizadas no dia
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM nfce_notas WHERE MODELO = '55' AND STATUS = 'AUTORIZADA' "
                    + "AND DATA_EMISSAO >= ? AND DATA_EMISSAO < ?")) {
                ps.setObject(1, ini);
                ps.setObject(2, fim);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) d.nfeAtivas = rs.getInt(1);
                }
            } catch (Exception semTabela) { d.nfeAtivas = null; }

            // ---- situacao dos caixas (nota da conferencia de dinheiro)
            TreeSet<Integer> caixas = new TreeSet<>();
            for (FechamentoCaixaPdf.Venda v : d.vendas) if (v.gaveta) caixas.add(v.grupoOrdem);
            notasCaixas(c, d, caixas, ini, fim);
        }
        return d;
    }

    /** Texto da ocorrencia do pedido cancelado (hora, origem, forma, cancelamento, notas e pedido refeito). */
    private static FechamentoCaixaPdf.Ocorrencia ocorrencia(Connection c, FechamentoCaixaPdf.Dados d, FechamentoCaixaPdf.Venda v,
                                                            int idCliente, boolean app, boolean outroDia) {
        String titulo = "Pedido " + v.pedido + " cancelado — " + FechamentoCaixaPdf.rs(v.valor)
                + (v.cliente.isEmpty() ? "" : " (" + v.cliente + ")") + ".";
        StringBuilder t = new StringBuilder();
        String forma = FechamentoCaixaPdf.CREDIARIO.equals(FechamentoCaixaPdf.classificar(v.forma, v.crediario)) ? "crediário"
                : v.forma.toLowerCase(new Locale("pt", "BR"));
        if (v.dataHora != null) {
            t.append(outroDia ? "Venda de " + v.dataHora.format(DIA) + " às " + v.dataHora.format(HORA) : "Lançado às " + v.dataHora.format(HORA));
            if (!outroDia) t.append(app ? " pelo app" : v.gaveta ? " no " + v.grupo : "");
            if (!forma.isEmpty()) t.append(" como ").append(forma);
            t.append(". ");
        }
        // notas fiscais ligadas ao pedido
        List<String> notas = notasDoPedido(c, v.pedido);
        if (!notas.isEmpty()) t.append(notas.size() == 1 ? "Nota: " : "Notas: ").append(String.join("; ", notas)).append(". ");
        // venda refeita: mesmo cliente e mesmo valor no dia, nao cancelada
        if (!outroDia) {
            for (FechamentoCaixaPdf.Venda r : d.vendas) {
                if (r.pedido == v.pedido || r.valor.compareTo(v.valor) != 0) continue;
                if (!r.cliente.equalsIgnoreCase(v.cliente)) continue;
                String fr = FechamentoCaixaPdf.CREDIARIO.equals(FechamentoCaixaPdf.classificar(r.forma, r.crediario)) ? "crediário"
                        : r.forma.toLowerCase(new Locale("pt", "BR"));
                t.append("Há outra venda do mesmo cliente e valor no dia: pedido ").append(r.pedido)
                        .append(r.dataHora == null ? "" : " às " + r.dataHora.format(HORA)).append(" (").append(fr).append("). ");
                break;
            }
        }
        // cancelamento (data, autorizacao, motivo)
        try (PreparedStatement ps = c.prepareStatement("SELECT data_cancelamento, admin_autorizador_1, admin_autorizador_2, usuario, motivo "
                + "FROM pedido_cancelamento WHERE venda_id = ?")) {
            ps.setLong(1, v.pedido);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    LocalDateTime dc = rs.getObject(1, LocalDateTime.class);
                    String a1 = nv(rs.getString(2)), a2 = nv(rs.getString(3)), motivo = nv(rs.getString(5));
                    t.append("Cancelado no sistema");
                    if (dc != null) {
                        t.append(dc.toLocalDate().equals(d.data) ? "" : " em " + dc.format(DIA)).append(" às ").append(dc.format(HORA));
                    }
                    if (!a1.isEmpty() || !a2.isEmpty()) {
                        t.append(", com autorização de ").append(a1.isEmpty() ? a2 : a2.isEmpty() || a2.equalsIgnoreCase(a1) ? a1 : a1 + " e " + a2);
                    }
                    t.append(". ");
                    if (!motivo.isEmpty()) t.append("Motivo: ").append(motivo).append(motivo.endsWith(".") ? " " : ". ");
                }
            }
        } catch (Exception semTabela) { /* base sem o modulo de cancelamento */ }
        t.append(outroDia ? "A venda era de outro dia: não altera os valores deste relatório."
                : "Não entra no faturamento do dia.");
        return new FechamentoCaixaPdf.Ocorrencia(titulo, t.toString().trim());
    }

    /** "NF-e 718 cancelada", "NFC-e 182 autorizada"... (venda_documento_fiscal e app_venda). */
    private static List<String> notasDoPedido(Connection c, long pedido) {
        Map<String, String> chaves = new LinkedHashMap<>();   // chave ou modelo/numero -> rotulo
        try (PreparedStatement ps = c.prepareStatement("SELECT modelo, numero, chave FROM venda_documento_fiscal WHERE venda_id = ?")) {
            ps.setLong(1, pedido);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String mod = nv(rs.getString(1)), ch = nv(rs.getString(3));
                    chaves.put(ch.isEmpty() ? mod + "/" + rs.getInt(2) : ch, ("55".equals(mod) ? "NF-e " : "NFC-e ") + rs.getInt(2));
                }
            }
        } catch (Exception ignorado) { }
        try (PreparedStatement ps = c.prepareStatement("SELECT NUMERO_NFE, CHAVE FROM app_venda WHERE ID_VENDA = ? AND NUMERO_NFE IS NOT NULL")) {
            ps.setLong(1, pedido);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String ch = nv(rs.getString(2));
                    String k = ch.isEmpty() ? "55/" + rs.getInt(1) : ch;
                    if (!chaves.containsKey(k)) chaves.put(k, "NF-e " + rs.getInt(1));
                }
            }
        } catch (Exception ignorado) { }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : chaves.entrySet()) {
            String st = "";
            if (e.getKey().length() == 44) {
                try (PreparedStatement ps = c.prepareStatement("SELECT STATUS FROM nfce_notas WHERE CHAVE = ? ORDER BY ID_NOTA DESC LIMIT 1")) {
                    ps.setString(1, e.getKey());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) st = nv(rs.getString(1)).toLowerCase(new Locale("pt", "BR"));
                    }
                } catch (Exception ignorado) { }
            }
            out.add(e.getValue() + (st.isEmpty() ? "" : " " + st));
        }
        return out;
    }

    /** Situacao dos caixas que venderam no dia: aberto desde quando, suprimento, fechamento. */
    private static void notasCaixas(Connection c, FechamentoCaixaPdf.Dados d, TreeSet<Integer> caixas,
                                    LocalDateTime ini, LocalDateTime fim) {
        if (caixas.isEmpty()) return;
        List<String> abertosAntes = new ArrayList<>(), outros = new ArrayList<>();
        LocalDateTime maisAntigo = null;
        boolean temSuprimento = false;
        StringBuilder in = new StringBuilder();
        for (Integer id : caixas) in.append(in.length() == 0 ? "" : ",").append(id);
        try (PreparedStatement ps = c.prepareStatement("SELECT id_caixa, status, data_abertura, data_fechamento, valor_abertura "
                + "FROM caixa WHERE id_caixa IN (" + in + ") ORDER BY id_caixa")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    String st = nv(rs.getString(2)).toUpperCase(Locale.ROOT);
                    LocalDateTime ab = rs.getObject(3, LocalDateTime.class), fe = rs.getObject(4, LocalDateTime.class);
                    BigDecimal sup = nz(rs.getBigDecimal(5));
                    if (sup.signum() > 0) temSuprimento = true;
                    boolean aberto = fe == null || st.contains("ABERT");
                    if (aberto && ab != null && ab.isBefore(ini)) {
                        abertosAntes.add(String.valueOf(id));
                        if (maisAntigo == null || ab.isBefore(maisAntigo)) maisAntigo = ab;
                    } else if (aberto) {
                        outros.add("o caixa " + id + " foi aberto às " + (ab == null ? "?" : ab.format(HORA))
                                + (sup.signum() > 0 ? " com suprimento de " + FechamentoCaixaPdf.rs(sup) : "") + " e está sem fechamento");
                    } else {
                        outros.add("o caixa " + id + " foi fechado em " + fe.format(DIA) + " às " + fe.format(HORA));
                    }
                }
            }
        } catch (Exception semTabela) { return; }
        List<String> frases = new ArrayList<>();
        if (!abertosAntes.isEmpty()) {
            String mes = maisAntigo.format(DateTimeFormatter.ofPattern("MMMM/yyyy", new Locale("pt", "BR")));
            frases.add(abertosAntes.size() == 1 ? "O caixa " + abertosAntes.get(0) + " está aberto desde " + mes + " sem fechamento"
                    : "Os caixas " + juntar(abertosAntes) + " estão abertos desde " + mes + " sem fechamento");
        }
        for (String o : outros) frases.add(frases.isEmpty() ? Character.toUpperCase(o.charAt(0)) + o.substring(1) : o);
        if (frases.isEmpty()) return;
        d.notasGaveta.add(String.join("; ", frases) + "; o valor de abertura (suprimento) não foi somado.");
    }

    private static String juntar(List<String> l) {
        if (l.size() <= 1) return l.isEmpty() ? "" : l.get(0);
        return String.join(", ", l.subList(0, l.size() - 1)) + " e " + l.get(l.size() - 1);
    }

    /** Empresa do cabecalho: a do CNPJ da Configuracao Fiscal; senao a primeira da tabela empresa. */
    private static FechamentoCaixaPdf.Empresa empresa(Connection c) {
        FechamentoCaixaPdf.Empresa e = new FechamentoCaixaPdf.Empresa();
        String cnpjFiscal = "";
        try {
            fiscal.ConfigFiscal.carregar();
            cnpjFiscal = nv(fiscal.ConfigFiscal.CNPJ_EMITENTE).replaceAll("\\D", "");
        } catch (Throwable ignorado) { }
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM empresa ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            boolean achou = false;
            while (rs.next()) {
                String cnpj = nv(rs.getString("cnpj")).replaceAll("\\D", "");
                if (achou && !cnpj.equals(cnpjFiscal)) continue;
                e.fantasia = nv(rs.getString("nome_fantasia"));
                e.razao = nv(rs.getString("razao_social"));
                e.cnpj = cnpj;
                e.ie = nv(rs.getString("inscricao_estadual"));
                String log = nv(rs.getString("logradouro")), num = nv(rs.getString("endereco"));
                String rua = log.isEmpty() ? num : num.isEmpty() || log.endsWith(num) ? log : log + ", " + num;
                List<String> p = new ArrayList<>();
                if (!rua.isEmpty()) p.add(rua);
                if (!nv(rs.getString("bairro")).isEmpty()) p.add(nv(rs.getString("bairro")));
                String cid = nv(rs.getString("cidade")), uf = nv(rs.getString("uf"));
                if (!cid.isEmpty() || !uf.isEmpty()) p.add(cid.isEmpty() ? uf : uf.isEmpty() ? cid : cid + " - " + uf);
                if (!nv(rs.getString("cep")).isEmpty()) p.add("CEP " + nv(rs.getString("cep")));
                e.endereco = String.join(" · ", p);
                achou = true;
                if (cnpjFiscal.isEmpty() || cnpj.equals(cnpjFiscal)) break;
            }
        } catch (Exception ignorado) { }
        if (e.razao.isEmpty()) {
            try {
                e.razao = nv(fiscal.ConfigFiscal.NOME_EMITENTE);
                e.cnpj = nv(fiscal.ConfigFiscal.CNPJ_EMITENTE);
            } catch (Throwable ignorado) { }
        }
        return e;
    }

    private static boolean coluna(Connection c, String tabela, String col) {
        try (ResultSet rc = c.getMetaData().getColumns(c.getCatalog(), null, tabela, col)) {
            return rc.next();
        } catch (Exception e) {
            return false;
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private static BigDecimal nz(BigDecimal b) { return b == null ? BigDecimal.ZERO : b; }
}
