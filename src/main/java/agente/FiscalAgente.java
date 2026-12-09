package agente;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.24.0: aba Fiscal do App de Vendas (Wi-Fi e internet): todas as notas emitidas pela loja no periodo -
 * NF-e (55) e NFC-e (65) da nfce_notas e NFS-e da tabela nfse (mesma consulta da tela Notas Fiscais do desktop).
 * Tocar na nota abre o DANFE / cupom / DANFSe em PDF. So le: nada e emitido, cancelado ou alterado aqui.
 */
final class FiscalAgente {

    private FiscalAgente() { }

    private static final int MAX_DIAS = 366;
    private static final int MAX_NOTAS = 500;

    /**
     * @param de   dd/MM/yyyy ou yyyy-MM-dd (vazio = 30 dias atras)
     * @param ate  idem (vazio = hoje)
     * @param tipo "", "NFE", "NFCE" ou "NFSE"
     * @param busca numero, pedido, chave, CPF/CNPJ ou nome (opcional)
     */
    static Map<String, Object> listar(String de, String ate, String tipo, String busca) throws Exception {
        Date fim = data(ate, new Date());
        Calendar c = Calendar.getInstance();
        c.setTime(fim);
        c.add(Calendar.DAY_OF_MONTH, -30);
        Date ini = data(de, c.getTime());
        if (ini.after(fim)) { Date t = ini; ini = fim; fim = t; }
        if ((fim.getTime() - ini.getTime()) / 86_400_000L > MAX_DIAS) throw new IllegalArgumentException("Periodo maximo de 1 ano.");
        String t = tipo == null ? "" : tipo.trim().toUpperCase();
        String b = busca == null ? "" : busca.trim().toLowerCase();
        String bDig = b.replaceAll("\\D", "");

        List<Map<String, Object>> l = new ArrayList<>();
        if (!"NFSE".equals(t)) {
            try {
                l.addAll(notasSefaz(ini, fim, t));
            } catch (java.sql.SQLException e) {
                AgenteVendas.log("Fiscal: NF-e / NFC-e nao listadas - " + ClienteAgente.msg(e));   // loja que nunca emitiu
            }
        }
        if (t.isEmpty() || "NFSE".equals(t)) l.addAll(notasServico(ini, fim));
        List<Map<String, Object>> pul = b.isEmpty() ? pulados(l) : new ArrayList<>();

        // busca
        if (!b.isEmpty()) {
            List<Map<String, Object>> f = new ArrayList<>();
            for (Map<String, Object> n : l) {
                String num = String.valueOf(n.get("numero")), ped = String.valueOf(n.get("pedido"));
                String doc = String.valueOf(n.get("documento")), nome = String.valueOf(n.get("cliente")).toLowerCase();
                String ch = String.valueOf(n.get("chave"));
                String loja = String.valueOf(n.get("loja")).toLowerCase(), origem = String.valueOf(n.get("origem")).toLowerCase();
                if (b.equals(num) || b.equals(ped) || nome.contains(b) || loja.contains(b) || origem.contains(b)
                        || (!bDig.isEmpty() && bDig.length() >= 4 && (doc.contains(bDig) || ch.contains(bDig)))) f.add(n);
            }
            l = f;
        }
        l.sort((x, y) -> String.valueOf(y.get("ordem")).compareTo(String.valueOf(x.get("ordem"))));
        boolean cortou = l.size() > MAX_NOTAS;
        if (cortou) l = new ArrayList<>(l.subList(0, MAX_NOTAS));

        int aut = 0, canc = 0, outras = 0;
        BigDecimal vAut = BigDecimal.ZERO;
        for (Map<String, Object> n : l) {
            n.remove("ordem");
            String st = String.valueOf(n.get("status"));
            if ("AUTORIZADA".equals(st)) { aut++; vAut = vAut.add((BigDecimal) n.get("valor")); }
            else if ("CANCELADA".equals(st)) canc++;
            else outras++;
        }
        SimpleDateFormat br = new SimpleDateFormat("dd/MM/yyyy");
        return Json.obj("ok", true, "de", br.format(ini), "ate", br.format(fim), "notas", l, "cortou", cortou,
                "autorizadas", aut, "valorAutorizadas", vAut, "canceladas", canc, "outras", outras, "pulados", pul);
    }

    /** NF-e / NFC-e da nfce_notas; nome do cliente pela ficha (CPF/CNPJ da nota). */
    private static List<Map<String, Object>> notasSefaz(Date ini, Date fim, String tipo) throws Exception {
        List<Map<String, Object>> l = new ArrayList<>();
        String sql = "SELECT * FROM nfce_notas WHERE DATA_EMISSAO >= ? AND DATA_EMISSAO < ?"
                + ("NFE".equals(tipo) ? " AND MODELO = '55'" : "NFCE".equals(tipo) ? " AND MODELO = '65'" : "")
                + " ORDER BY DATA_EMISSAO DESC LIMIT 2000";
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm"), o = new SimpleDateFormat("yyyyMMddHHmmss");
        try (Connection c = ClienteAgente.conexao()) {
            Map<String, String> nomes = nomesPorDocumento(c);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                // 1.29.0: DATA_EMISSAO esta na hora local do MySQL; LocalDateTime evita o desvio de 3h (serverTimezone=UTC)
                ps.setObject(1, new Timestamp(ini.getTime()).toLocalDateTime());
                ps.setObject(2, new Timestamp(fim.getTime() + 86_400_000L).toLocalDateTime());
                try (ResultSet rs = ps.executeQuery()) {
                    boolean temForma = temColuna(rs, "FORMA_PAGAMENTO");
                    while (rs.next()) {
                        boolean nfe = "55".equals(nvl(rs.getString("MODELO")).trim());
                        java.time.LocalDateTime dt = rs.getObject("DATA_EMISSAO", java.time.LocalDateTime.class);
                        Timestamp d = dt == null ? null : Timestamp.valueOf(dt);
                        String doc = nvl(rs.getString("CPF_CNPJ_DEST")).replaceAll("\\D", "");
                        String status = nvl(rs.getString("STATUS")).trim();
                        String chave = nvl(rs.getString("CHAVE")).trim();
                        String motivo = nvl(rs.getString("MOTIVO"));
                        BigDecimal valor = rs.getBigDecimal("VALOR_TOTAL") == null ? BigDecimal.ZERO : rs.getBigDecimal("VALOR_TOTAL");
                        String nomeXml = "";
                        if (("AUTORIZADA".equalsIgnoreCase(status) || "CANCELADA".equalsIgnoreCase(status)) && chave.length() == 44) {
                            // o XML autorizado e a verdade (numero reaproveitado pode ter deixado dados de outra tentativa)
                            relatoriofiscal.RelatorioFiscalRepository.Linha x = new relatoriofiscal.RelatorioFiscalRepository.Linha();
                            x.chave = chave;
                            x.cpfCnpj = doc;
                            x.motivo = motivo;
                            x.valor = valor;
                            x.data = d;
                            x.situacao = relatoriofiscal.RelatorioFiscalRepository.Situacao.de(status.toUpperCase());
                            relatoriofiscal.RelatorioFiscalRepository.usarXmlAutorizado(x);
                            doc = x.cpfCnpj.replaceAll("\\D", "");
                            nomeXml = x.nome;
                            motivo = x.motivo;
                            if (x.valor != null) valor = x.valor;
                            d = x.data;
                        }
                        String nome = !nomeXml.isEmpty() ? nomeXml
                                : doc.isEmpty() ? (nfe ? "" : "Consumidor final") : nomes.getOrDefault(doc, "");
                        l.add(Json.obj("tipo", nfe ? "NFE" : "NFCE", "tipoTexto", nfe ? "NF-e" : "NFC-e",
                                "id", rs.getInt("ID_NOTA"), "numero", rs.getLong("NUMERO"), "serie", String.valueOf(rs.getInt("SERIE")),
                                "data", d == null ? "" : f.format(d), "ordem", d == null ? "0" : o.format(d),
                                "pedido", rs.getLong("ID_PEDIDO"), "documento", doc, "cliente", nome,
                                "valor", valor,
                                "status", status, "mensagem", motivo,
                                "chave", chave, "homologacao", false,
                                "formaNota", temForma ? nvl(rs.getString("FORMA_PAGAMENTO")).trim() : ""));
                    }
                }
            }
            enriquecer(c, l);
        }
        return l;
    }

    private static boolean temColuna(ResultSet rs, String nome) {
        try {
            java.sql.ResultSetMetaData md = rs.getMetaData();
            for (int i = 1; i <= md.getColumnCount(); i++) if (nome.equalsIgnoreCase(md.getColumnLabel(i))) return true;
        } catch (Exception ignored) { }
        return false;
    }

    /**
     * 1.29.0: completa cada NF-e / NFC-e com o que faltava para nao confundir:
     * loja emitente (CNPJ da chave + nome da tabela empresa), origem (App de Vendas ou PDV da loja),
     * forma de pagamento da venda e aviso quando a forma da nota nao bate com a da venda.
     */
    private static void enriquecer(Connection c, List<Map<String, Object>> l) {
        if (l.isEmpty()) return;
        Map<String, String> lojas = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM empresa"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String cnpj = nvl(rs.getString("cnpj")).replaceAll("\\D", "");
                String nome = temColuna(rs, "nome_filial") ? nvl(rs.getString("nome_filial")).trim() : "";
                if (nome.isEmpty()) nome = nvl(rs.getString("nome_fantasia")).trim();
                if (nome.isEmpty()) nome = nvl(rs.getString("razao_social")).trim();
                if (!cnpj.isEmpty()) lojas.putIfAbsent(cnpj, nome);
            }
        } catch (Exception ignored) {
            // sem tabela empresa: mostra so o CNPJ
        }
        StringBuilder ped = new StringBuilder(), ch = new StringBuilder();
        for (Map<String, Object> n : l) {
            long p = ((Number) n.get("pedido")).longValue();
            if (p > 0) ped.append(ped.length() == 0 ? "" : ",").append(p);
            String k = String.valueOf(n.get("chave"));
            if (k.matches("\\d{44}")) ch.append(ch.length() == 0 ? "" : ",").append('\'').append(k).append('\'');
        }
        Map<Long, String[]> vendas = new HashMap<>();
        if (ped.length() > 0) {
            try (PreparedStatement ps = c.prepareStatement("SELECT id, forma_pagamento, nome_cliente FROM vendas WHERE id IN (" + ped + ")");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) vendas.put(rs.getLong(1), new String[]{nvl(rs.getString(2)).trim(), nvl(rs.getString(3)).trim()});
            } catch (Exception ignored) {
                // base sem a tabela vendas no formato esperado
            }
        }
        Map<String, String> app = new HashMap<>();
        if (ch.length() > 0) {
            try (PreparedStatement ps = c.prepareStatement("SELECT ID, CHAVE, OPERADOR FROM app_venda WHERE CHAVE IN (" + ch + ")");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) app.put(nvl(rs.getString(2)).trim(), "App de Vendas - APP-" + rs.getInt(1)
                        + (nvl(rs.getString(3)).trim().isEmpty() ? "" : " - vendedor " + rs.getString(3).trim()));
            } catch (Exception ignored) {
                // App de Vendas nunca usado nesta loja
            }
        }
        for (Map<String, Object> n : l) {
            String k = String.valueOf(n.get("chave"));
            String cnpj = k.matches("\\d{44}") ? k.substring(6, 20) : "";
            String nomeLoja = lojas.getOrDefault(cnpj, "");
            n.put("lojaCnpj", cnpj);
            n.put("loja", nomeLoja.isEmpty() ? (cnpj.isEmpty() ? "" : "CNPJ " + cnpj) : nomeLoja);
            n.put("origem", app.getOrDefault(k, ((Number) n.get("pedido")).longValue() > 0 ? "Sistema da loja (PDV / Faturamento)" : ""));
            String[] v = vendas.get(((Number) n.get("pedido")).longValue());
            String formaVenda = v == null ? "" : v[0];
            n.put("formaVenda", formaVenda);
            if ("".equals(String.valueOf(n.get("cliente"))) && v != null) n.put("cliente", v[1]);
            String fn = String.valueOf(n.get("formaNota"));
            n.put("formaDiferente", !formaVenda.isEmpty() && !fn.isEmpty() && crediario(formaVenda) != crediario(fn));
        }
    }

    private static boolean crediario(String forma) {
        String f = forma.toUpperCase();
        return f.contains("CREDIA") || f.contains("CREDIÁ") || f.contains("A PRAZO");
    }

    /**
     * 1.29.0: numeros que faltam na sequencia das notas listadas (por modelo e serie), tirando os inutilizados.
     * Ex.: NF-e 710..720 sem a 715 -> avisa que a 715 nao esta no sistema.
     */
    private static List<Map<String, Object>> pulados(List<Map<String, Object>> l) {
        Map<String, java.util.TreeSet<Long>> seq = new java.util.TreeMap<>();
        for (Map<String, Object> n : l) {
            String t = String.valueOf(n.get("tipo"));
            long num = ((Number) n.get("numero")).longValue();
            if (num <= 0 || !("NFE".equals(t) || "NFCE".equals(t))) continue;
            seq.computeIfAbsent(t + "|" + n.get("serie"), x -> new java.util.TreeSet<>()).add(num);
        }
        List<Map<String, Object>> r = new ArrayList<>();
        for (Map.Entry<String, java.util.TreeSet<Long>> e : seq.entrySet()) {
            String[] ts = e.getKey().split("\\|");
            String modelo = "NFE".equals(ts[0]) ? "55" : "65";
            List<Long> faltam = new ArrayList<>();
            long ant = -1;
            for (long n : e.getValue()) {
                if (ant > 0) for (long x = ant + 1; x < n && faltam.size() < 50; x++) if (!inutilizado(modelo, ts[1], x)) faltam.add(x);
                ant = n;
            }
            if (!faltam.isEmpty()) r.add(Json.obj("tipoTexto", "NFE".equals(ts[0]) ? "NF-e" : "NFC-e", "serie", ts[1], "numeros", faltam));
        }
        return r;
    }

    private static boolean inutilizado(String modelo, String serie, long numero) {
        try (Connection c = ClienteAgente.conexao();
             PreparedStatement ps = c.prepareStatement("SELECT 1 FROM numeracao_inutilizada WHERE modelo = ? AND serie = ? AND ? BETWEEN numero_inicial AND numero_final")) {
            ps.setString(1, modelo);
            ps.setInt(2, Integer.parseInt(serie.trim()));
            ps.setLong(3, numero);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (Exception e) {
            return false;   // sem a tabela: nenhum inutilizado registrado
        }
    }

    /**
     * 1.29.0: situacao da nota na SEFAZ (consulta pela chave com o certificado da loja - sem captcha).
     * So le: nao altera nada no banco.
     */
    static Map<String, Object> consultarSefaz(String chave) {
        String k = chave == null ? "" : chave.replaceAll("\\D", "");
        if (k.length() != 44) throw new IllegalArgumentException("Chave de acesso invalida (precisa ter 44 numeros).");
        if (!dvOk(k)) throw new IllegalArgumentException("Chave de acesso com digito verificador errado.");
        fiscal.RetornoNfce r = new fiscal.sefaz.SefazNfeClient().consultarProtocolo(k);
        String c = nvl(r.cStat).trim(), situacao;
        if (r.semResposta) situacao = "SEM RESPOSTA";
        else if ("100".equals(c) || "150".equals(c)) situacao = "AUTORIZADA";
        else if ("101".equals(c) || "151".equals(c) || "155".equals(c)) situacao = "CANCELADA";
        else if ("110".equals(c) || "301".equals(c) || "302".equals(c) || "303".equals(c)) situacao = "DENEGADA";
        else if ("217".equals(c)) situacao = "NAO CONSTA NA SEFAZ";
        else situacao = "OUTRA";
        return Json.obj("ok", true, "chave", k, "situacao", situacao, "cStat", c, "motivo", nvl(r.motivo),
                "protocolo", nvl(r.protocolo), "dataAutorizacao", nvl(r.dataAutorizacao));
    }

    /** Digito verificador da chave (modulo 11, pesos 2..9 da direita para a esquerda). */
    static boolean dvOk(String k) {
        int soma = 0, peso = 2;
        for (int i = 42; i >= 0; i--) {
            soma += (k.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11, dv = resto < 2 ? 0 : 11 - resto;
        return dv == k.charAt(43) - '0';
    }

    /** CPF/CNPJ (so digitos) -> nome da ficha do cliente. */
    private static Map<String, String> nomesPorDocumento(Connection c) {
        Map<String, String> m = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT cpf_cnpj, nome FROM cadastro WHERE cpf_cnpj IS NOT NULL AND cpf_cnpj <> ''");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) m.putIfAbsent(nvl(rs.getString(1)).replaceAll("\\D", ""), nvl(rs.getString(2)).trim());
        } catch (Exception ignored) {
            // cadastro sem cpf_cnpj: mostra so o documento
        }
        return m;
    }

    private static List<Map<String, Object>> notasServico(Date ini, Date fim) {
        List<Map<String, Object>> l = new ArrayList<>();
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm"), o = new SimpleDateFormat("yyyyMMddHHmmss");
        try {
            for (nfse.Nfse n : new nfse.NfseRepository().listar(ini, fim, null)) {
                long num = 0;
                try { num = n.numeroNfse.isEmpty() ? 0 : Long.parseLong(n.numeroNfse.trim()); } catch (Exception ignored) { }
                String msg = "CANCELADA".equals(n.status) ? "Cancelada" + (n.motivoCancelamento.isEmpty() ? "" : ": " + n.motivoCancelamento)
                        : (n.numeroNfse.isEmpty() ? "DPS " + n.numeroDps + (n.mensagem.isEmpty() ? "" : " - ") : "") + n.mensagem.replace('\n', ' ');
                l.add(Json.obj("tipo", "NFSE", "tipoTexto", "NFS-e", "id", n.id, "numero", num, "serie", n.serie,
                        "data", n.dataEmissao == null ? "" : f.format(n.dataEmissao),
                        "ordem", n.dataEmissao == null ? "0" : o.format(n.dataEmissao),
                        "pedido", n.idVenda, "documento", nvl(n.tomadorDoc).replaceAll("\\D", ""), "cliente", nvl(n.tomadorNome),
                        "valor", n.valor == null ? BigDecimal.ZERO : n.valor, "status", nvl(n.status), "mensagem", msg,
                        "chave", nvl(n.chave), "homologacao", "2".equals(n.ambiente)));
            }
        } catch (Throwable t) {
            AgenteVendas.log("Fiscal: NFS-e nao listadas - " + ClienteAgente.msg(t));   // sistema sem NFS-e configurada
        }
        return l;
    }

    /** PDF da nota: NF-e (DANFE A4), NFC-e (cupom) pela chave; NFS-e (DANFSe) pelo id. */
    static AgenteVendas.Resposta documento(String tipo, String chave, int id) {
        if ("NFSE".equalsIgnoreCase(tipo)) {
            try {
                nfse.Nfse n = new nfse.NfseRepository().carregar(id);
                if (n == null) return AgenteVendas.Resposta.erro(404, "NFS-e nao encontrada.");
                byte[] pdf = new nfse.EmissorNfse().danfse(id);
                AgenteVendas.Resposta r = new AgenteVendas.Resposta();
                r.tipo = "application/pdf";
                r.dados = pdf;
                r.disposicao = "inline; filename=\"DANFSe-" + (n.numeroNfse.isEmpty() ? String.valueOf(id) : n.numeroNfse)
                        + ("CANCELADA".equals(n.status) ? "-CANCELADA" : "") + ".pdf\"";
                return r;
            } catch (Throwable t) {
                return AgenteVendas.Resposta.erro(404, "DANFSe nao disponivel: " + ClienteAgente.msg(t));
            }
        }
        return DocumentoPainel.atender("danfe", chave);
    }

    private static Date data(String s, Date padrao) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return zerar(padrao);
        for (String fmt : new String[]{"yyyy-MM-dd", "dd/MM/yyyy"}) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(fmt);
                f.setLenient(false);
                return zerar(f.parse(t));
            } catch (Exception ignored) { }
        }
        throw new IllegalArgumentException("Data invalida: " + t);
    }

    private static Date zerar(Date d) {
        Calendar c = Calendar.getInstance();
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTime();
    }

    private static String nvl(String s) { return s == null ? "" : s; }
}
