package relatoriofiscal;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ============================================================================
 *  RELATORIO FISCAL - NF-e (55) e NFC-e (65) - consulta
 * ============================================================================
 *  Fonte: nfce_notas (numeracao de todas as notas emitidas pelo sistema: NFC-e do
 *  caixa, NF-e do caixa e NF-e do Faturamento) + numeracao_inutilizada.
 *
 *  Para cada modelo/serie, no periodo (data de emissao / data da inutilizacao):
 *    - todas as notas, com a situacao (autorizada, cancelada, inutilizada...);
 *    - as faixas inutilizadas;
 *    - os numeros SEM NOTA dentro da sequencia do periodo (buracos), que precisam
 *      ser usados ou inutilizados na SEFAZ;
 *    - resumo por situacao (quantidade e valor) e o total geral.
 * ============================================================================
 */
public class RelatorioFiscalRepository {

    /** Situacao fiscal usada no relatorio (agrupa os STATUS da nfce_notas). */
    public enum Situacao {
        AUTORIZADA("Emitidas (autorizadas)", true),
        CANCELADA("Canceladas", false),
        INUTILIZADA("Inutilizadas / inativadas", false),
        DENEGADA("Denegadas", false),
        DESCARTADA("Descartadas (nº já existente na SEFAZ)", false),
        NAO_AUTORIZADA("Não autorizadas (rejeitadas / pendentes)", false),
        SEM_NOTA("Números sem nota (usar ou inutilizar)", false);

        public final String titulo;
        /** Entra no valor faturado (so as autorizadas). */
        public final boolean fatura;

        Situacao(String titulo, boolean fatura) { this.titulo = titulo; this.fatura = fatura; }

        public String curto() {
            switch (this) {
                case AUTORIZADA: return "AUTORIZADA";
                case CANCELADA: return "CANCELADA";
                case INUTILIZADA: return "INUTILIZADA";
                case DENEGADA: return "DENEGADA";
                case DESCARTADA: return "DESCARTADA";
                case NAO_AUTORIZADA: return "NÃO AUTORIZADA";
                default: return "SEM NOTA";
            }
        }

        public static Situacao de(String status) {
            String s = status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT);
            switch (s) {
                case "AUTORIZADA": return AUTORIZADA;
                case "CANCELADA": return CANCELADA;
                case "INUTILIZADA": case "INUTILIZADO": case "INATIVA": case "INATIVADA": case "INATIVO": return INUTILIZADA;
                case "DENEGADA": return DENEGADA;
                case "DESCARTADA": return DESCARTADA;
                default: return NAO_AUTORIZADA;   // REJEITADA, PENDENTE, SEM_RESPOSTA, VERIFICAR...
            }
        }
    }

    public static class Filtro {
        public LocalDate dataInicial, dataFinal;
        /** null = 55 e 65. */
        public String modelo;
        /** < 0 = todas. */
        public int serie = -1;
        public boolean listarNaoAutorizadas = true;
        public boolean listarSemNota = true;
        /** 1.12.0: so as notas deste CNPJ emitente (pela chave). null = todas. Notas sem chave sempre entram. */
        public String cnpj;
    }

    /** Uma linha do relatorio: uma nota, ou uma faixa (inutilizada / sem nota). */
    public static class Linha {
        public String modelo = "";
        public int serie;
        public int numeroInicial, numeroFinal;
        public Timestamp data;
        public Situacao situacao;
        public String status = "";
        public String cpfCnpj = "", nome = "";
        public String chave = "", protocolo = "", motivo = "";
        public BigDecimal valor;

        public int quantidade() { return numeroFinal - numeroInicial + 1; }

        public String numeroTexto() {
            return numeroFinal > numeroInicial ? numeroInicial + " a " + numeroFinal : String.valueOf(numeroInicial);
        }
    }

    /** Totais por situacao (quantidade de numeros e valor). */
    public static class Totais {
        public final Map<Situacao, Integer> qtd = new EnumMap<>(Situacao.class);
        public final Map<Situacao, BigDecimal> valor = new EnumMap<>(Situacao.class);

        public void somar(Linha l) {
            qtd.merge(l.situacao, l.quantidade(), Integer::sum);
            if (l.valor != null) valor.merge(l.situacao, l.valor, BigDecimal::add);
        }

        public void somar(Totais t) {
            t.qtd.forEach((k, v) -> qtd.merge(k, v, Integer::sum));
            t.valor.forEach((k, v) -> valor.merge(k, v, BigDecimal::add));
        }

        public int qtd(Situacao s) { return qtd.getOrDefault(s, 0); }

        public BigDecimal valor(Situacao s) { return valor.getOrDefault(s, BigDecimal.ZERO); }

        /** Todos os numeros usados na sequencia (sem contar os buracos). */
        public int numerosUsados() {
            int t = 0;
            for (Map.Entry<Situacao, Integer> e : qtd.entrySet()) if (e.getKey() != Situacao.SEM_NOTA) t += e.getValue();
            return t;
        }
    }

    /** Um modelo/serie. */
    public static class Secao {
        public String modelo = "";
        public int serie;
        public final List<Linha> linhas = new ArrayList<>();
        public final Totais totais = new Totais();
        public int menorNumero, maiorNumero;
        /** ULTIMO_NUMERO atual da controle_numeracao (0 = nao cadastrada). */
        public int ultimoNumeroControle;

        public String documento() { return "55".equals(modelo) ? "NF-e" : "65".equals(modelo) ? "NFC-e" : "SE".equals(modelo) ? "NFS-e" : "Modelo " + modelo; }
        public boolean nfse() { return "SE".equals(modelo); }
    }

    public static class Resultado {
        public Filtro filtro;
        public final List<Secao> secoes = new ArrayList<>();
        public final Totais totalNfe = new Totais();
        public final Totais totalNfce = new Totais();
        /** 1.13.1: NFS-e (nota de servico - padrao nacional). */
        public final Totais totalNfse = new Totais();
        public final Totais totalGeral = new Totais();
        public String banco = "";
    }

    // =====================================================================
    public Resultado consultar(Filtro f) throws Exception {
        if (f.dataInicial == null || f.dataFinal == null) throw new Exception("Informe o período.");
        if (f.dataFinal.isBefore(f.dataInicial)) throw new Exception("A data final é anterior à data inicial.");
        Resultado res = new Resultado();
        res.filtro = f;
        try (Connection c = util.Conexao.getConexao()) {
            if (c == null) throw new SQLException("util.Conexao.getConexao() retornou null.");
            InutilizacaoRepository.garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT DATABASE()"); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) res.banco = InutilizacaoRepository.nv(rs.getString(1));
            }
            if (!InutilizacaoRepository.tabelaExiste(c, "nfce_notas")) {
                throw new Exception("A tabela nfce_notas ainda não existe neste banco (nenhuma nota emitida pelo sistema).");
            }
            Timestamp ini = Timestamp.valueOf(f.dataInicial.atStartOfDay());
            Timestamp fimExcl = Timestamp.valueOf(f.dataFinal.plusDays(1).atStartOfDay());

            Map<String, Secao> secoes = new LinkedHashMap<>();
            Map<String, List<Linha>> notas = new LinkedHashMap<>();
            for (Linha l : notasDoPeriodo(c, f, ini, fimExcl)) {
                notas.computeIfAbsent(chave(l.modelo, l.serie), k -> new ArrayList<>()).add(l);
                secao(secoes, l.modelo, l.serie);
            }

            // faixas inutilizadas (registradas) no periodo
            InutilizacaoRepository inutRepo = new InutilizacaoRepository();
            List<InutilizacaoRepository.Inutilizacao> todasInut = inutRepo.listar(c, f.modelo, f.serie);
            Map<String, List<Linha>> faixasInut = new LinkedHashMap<>();
            for (InutilizacaoRepository.Inutilizacao u : todasInut) {
                if (u.data == null || u.data.before(ini) || !u.data.before(fimExcl)) continue;
                Linha l = new Linha();
                l.modelo = u.modelo;
                l.serie = u.serie;
                l.numeroInicial = u.numeroInicial;
                l.numeroFinal = u.numeroFinal;
                l.data = u.data;
                l.situacao = Situacao.INUTILIZADA;
                l.status = "INUTILIZADA";
                l.protocolo = u.protocolo;
                l.motivo = (u.justificativa.isEmpty() ? "" : u.justificativa)
                        + ("MANUAL".equalsIgnoreCase(u.origem) ? (u.justificativa.isEmpty() ? "" : " - ") + "registrada manualmente" : "");
                faixasInut.computeIfAbsent(chave(l.modelo, l.serie), k -> new ArrayList<>()).add(l);
                secao(secoes, l.modelo, l.serie);
            }

            List<String> chaves = new ArrayList<>(secoes.keySet());
            chaves.sort((a, b) -> {
                Secao x = secoes.get(a), y = secoes.get(b);
                int m = y.modelo.compareTo(x.modelo);        // 65 (NFC-e) antes de 55 (NF-e)
                return m != 0 ? m : Integer.compare(x.serie, y.serie);
            });

            for (String k : chaves) {
                Secao s = secoes.get(k);
                s.ultimoNumeroControle = ultimoControle(c, s.modelo, s.serie);
                List<Linha> ln = notas.getOrDefault(k, new ArrayList<>());
                List<Linha> fx = faixasInut.getOrDefault(k, new ArrayList<>());

                // notas INUTILIZADA cobertas por uma faixa mostrada -> a faixa ja representa
                List<Linha> lista = new ArrayList<>();
                for (Linha l : ln) {
                    if (l.situacao == Situacao.INUTILIZADA && coberto(fx, l.numeroInicial)) continue;
                    lista.add(l);
                }
                lista.addAll(fx);

                // faixa de numeros do periodo
                int menor = Integer.MAX_VALUE, maior = 0;
                for (Linha l : lista) {
                    menor = Math.min(menor, l.numeroInicial);
                    maior = Math.max(maior, l.numeroFinal);
                }
                if (lista.isEmpty()) continue;
                s.menorNumero = menor;
                s.maiorNumero = maior;

                // buracos: numeros sem nota e sem inutilizacao (qualquer data) dentro da faixa
                List<Linha> buracos = buracos(c, s, menor, maior, todasInut);

                for (Linha l : lista) s.totais.somar(l);
                for (Linha l : buracos) s.totais.somar(l);

                for (Linha l : lista) {
                    if (!f.listarNaoAutorizadas && (l.situacao == Situacao.NAO_AUTORIZADA)) continue;
                    s.linhas.add(l);
                }
                if (f.listarSemNota) s.linhas.addAll(buracos);
                s.linhas.sort((a, b) -> Integer.compare(a.numeroInicial, b.numeroInicial));

                res.secoes.add(s);
                ("55".equals(s.modelo) ? res.totalNfe : res.totalNfce).somar(s.totais);
                res.totalGeral.somar(s.totais);
            }
        }
        if (f.modelo == null || "SE".equals(f.modelo)) secoesNfse(res, f);
        return res;
    }

    /** 1.13.1: NFS-e do periodo (ambiente configurado na NFS-e), uma secao por serie da DPS. */
    private void secoesNfse(Resultado res, Filtro f) {
        try {
            String amb = new nfse.NfseRepository().config().ambiente;
            java.util.Date de = Timestamp.valueOf(f.dataInicial.atStartOfDay());
            java.util.Date ate = Timestamp.valueOf(f.dataFinal.atStartOfDay());
            Map<String, Secao> porSerie = new LinkedHashMap<>();
            String doc = f.cnpj == null ? "" : f.cnpj.replaceAll("\\D", "");
            for (nfse.Nfse n : new nfse.NfseRepository().listar(de, ate, null)) {
                if (!amb.equals(n.ambiente)) continue;
                if (doc.length() == 14 && n.chave.length() == 50 && !n.chave.contains(doc)) continue;
                int serie = 0;
                try { serie = Integer.parseInt(n.serie); } catch (Exception ignorar) { }
                if (f.serie >= 0 && f.serie != serie) continue;
                Linha l = new Linha();
                l.modelo = "SE";
                l.serie = serie;
                int num = 0;
                try { num = n.numeroNfse.isEmpty() ? (int) n.numeroDps : Integer.parseInt(n.numeroNfse); } catch (Exception e) { num = (int) n.numeroDps; }
                l.numeroInicial = num;
                l.numeroFinal = num;
                l.data = n.dataEmissao == null ? null : new Timestamp(n.dataEmissao.getTime());
                l.status = n.status;
                l.situacao = Situacao.de(n.status);
                l.cpfCnpj = n.tomadorDoc;
                l.nome = n.tomadorNome;
                l.chave = n.chave;
                l.protocolo = n.codVerificacao.isEmpty() ? "" : "Cód. verif. " + n.codVerificacao;
                l.motivo = "DPS " + n.serie + "/" + n.numeroDps + " - " + nfse.ConfigNfse.nomeMunicipio(n.municipio)
                        + ("CANCELADA".equals(n.status) ? " - cancelada: " + n.motivoCancelamento
                        : l.situacao == Situacao.NAO_AUTORIZADA ? " - " + n.mensagem.replace('\n', ' ') : "")
                        + ("2".equals(n.ambiente) ? " (HOMOLOGAÇÃO)" : "");
                l.valor = n.valor;
                Secao s = porSerie.get(n.serie);
                if (s == null) {
                    s = new Secao();
                    s.modelo = "SE";
                    s.serie = serie;
                    porSerie.put(n.serie, s);
                }
                s.totais.somar(l);
                if (f.listarNaoAutorizadas || l.situacao != Situacao.NAO_AUTORIZADA) s.linhas.add(l);
            }
            for (Secao s : porSerie.values()) {
                s.linhas.sort((a, b) -> Integer.compare(a.numeroInicial, b.numeroInicial));
                int menor = Integer.MAX_VALUE, maior = 0;
                for (Linha l : s.linhas) { menor = Math.min(menor, l.numeroInicial); maior = Math.max(maior, l.numeroFinal); }
                s.menorNumero = menor == Integer.MAX_VALUE ? 0 : menor;
                s.maiorNumero = maior;
                res.secoes.add(s);
                res.totalNfse.somar(s.totais);
                res.totalGeral.somar(s.totais);
            }
        } catch (Exception semNfse) {
            System.err.println("[Relatorio fiscal] NFS-e: " + semNfse.getMessage());
        }
    }

    // =====================================================================
    private List<Linha> notasDoPeriodo(Connection c, Filtro f, Timestamp ini, Timestamp fimExcl) throws SQLException {
        boolean temValor = colunaExiste(c, "nfce_notas", "VALOR_TOTAL");
        boolean temPedidos = InutilizacaoRepository.tabelaExiste(c, "pedidos_finalizados");
        boolean temCadastro = temPedidos && InutilizacaoRepository.tabelaExiste(c, "cadastro");
        boolean temFat = InutilizacaoRepository.tabelaExiste(c, "fat_nota");

        StringBuilder sql = new StringBuilder("SELECT n.ID_NOTA, n.MODELO, n.SERIE, n.NUMERO, n.STATUS, n.DATA_EMISSAO, ")
                .append("n.CHAVE, n.PROTOCOLO, n.CPF_CNPJ_DEST, n.MOTIVO, ")
                .append(temValor ? "n.VALOR_TOTAL" : "NULL").append(" AS VALOR_NOTA, ")
                .append(temPedidos ? "p.VALOR_TOTAL_PEDIDO" : "NULL").append(" AS VALOR_PEDIDO, ")
                .append(temFat ? "(SELECT f.VALOR_TOTAL FROM fat_nota f WHERE f.ID_NOTA_CONTROLE = n.ID_NOTA AND f.NUMERO = n.NUMERO AND f.MODELO = n.MODELO ORDER BY f.ID_FAT DESC LIMIT 1)" : "NULL")
                .append(" AS VALOR_FAT, ")
                .append(temFat ? "(SELECT f.NOME_CLIENTE FROM fat_nota f WHERE f.ID_NOTA_CONTROLE = n.ID_NOTA AND f.NUMERO = n.NUMERO AND f.MODELO = n.MODELO ORDER BY f.ID_FAT DESC LIMIT 1)" : "NULL")
                .append(" AS NOME_FAT, ")
                .append(temCadastro ? "(SELECT cd.nome FROM cadastro cd WHERE cd.id = p.COD_CLIENTE LIMIT 1)" : "NULL")
                .append(" AS NOME_CAD ")
                .append("FROM nfce_notas n ")
                .append(temPedidos ? "LEFT JOIN pedidos_finalizados p ON p.ID_PEDIDO = n.ID_PEDIDO " : "")
                .append("WHERE n.DATA_EMISSAO >= ? AND n.DATA_EMISSAO < ? AND n.MODELO IN ('55','65')");
        if (f.modelo != null) sql.append(" AND n.MODELO = ?");
        if (f.serie >= 0) sql.append(" AND n.SERIE = ?");
        sql.append(" ORDER BY n.MODELO DESC, n.SERIE, n.NUMERO");

        List<Linha> l = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            // 1.29.0: DATA_EMISSAO e gravada na hora local do MySQL; LocalDateTime evita o desvio de 3h do serverTimezone=UTC
            ps.setObject(i++, ini.toLocalDateTime());
            ps.setObject(i++, fimExcl.toLocalDateTime());
            if (f.modelo != null) ps.setString(i++, f.modelo);
            if (f.serie >= 0) ps.setInt(i, f.serie);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Linha x = new Linha();
                    x.modelo = InutilizacaoRepository.nv(rs.getString("MODELO")).trim();
                    x.serie = rs.getInt("SERIE");
                    x.numeroInicial = x.numeroFinal = rs.getInt("NUMERO");
                    x.status = InutilizacaoRepository.nv(rs.getString("STATUS")).trim().toUpperCase(java.util.Locale.ROOT);
                    x.situacao = Situacao.de(x.status);
                    java.time.LocalDateTime dt = rs.getObject("DATA_EMISSAO", java.time.LocalDateTime.class);
                    x.data = dt == null ? null : Timestamp.valueOf(dt);
                    x.chave = InutilizacaoRepository.nv(rs.getString("CHAVE")).trim();
                    if (f.cnpj != null && x.chave.length() == 44 && !x.chave.substring(6, 20).equals(f.cnpj)) continue;
                    x.protocolo = InutilizacaoRepository.nv(rs.getString("PROTOCOLO")).trim();
                    x.cpfCnpj = InutilizacaoRepository.nv(rs.getString("CPF_CNPJ_DEST")).trim();
                    x.motivo = InutilizacaoRepository.nv(rs.getString("MOTIVO")).trim();
                    String nome = InutilizacaoRepository.nv(rs.getString("NOME_FAT")).trim();
                    if (nome.isEmpty()) nome = InutilizacaoRepository.nv(rs.getString("NOME_CAD")).trim();
                    x.nome = nome;
                    BigDecimal v = rs.getBigDecimal("VALOR_NOTA");
                    if (v == null) v = rs.getBigDecimal("VALOR_FAT");
                    if (v == null && (x.situacao == Situacao.AUTORIZADA || x.situacao == Situacao.CANCELADA)) {
                        v = rs.getBigDecimal("VALOR_PEDIDO");
                    }
                    // valor so faz sentido para nota que chegou a existir na SEFAZ
                    x.valor = (x.situacao == Situacao.AUTORIZADA || x.situacao == Situacao.CANCELADA
                            || x.situacao == Situacao.DENEGADA) ? v : null;
                    if (x.situacao == Situacao.AUTORIZADA || x.situacao == Situacao.CANCELADA || x.situacao == Situacao.DENEGADA) {
                        usarXmlAutorizado(x);
                    }
                    l.add(x);
                }
            }
        }
        return l;
    }

    /**
     * 1.29.0: o XML autorizado e a verdade da nota. Quando o numero foi reaproveitado (rejeicao 539 de outra
     * tentativa), o banco pode ter ficado com o destinatario / valor / hora da tentativa que perdeu.
     */
    public static void usarXmlAutorizado(Linha x) {
        if (x.chave == null || x.chave.length() != 44) return;
        String xml = lerXml(x.chave);
        if (xml == null) return;
        String dest = tag(xml, "dest");
        if (dest != null) {
            String doc = tag(dest, "CNPJ");
            if (doc == null) doc = tag(dest, "CPF");
            if (doc == null) doc = tag(dest, "idEstrangeiro");
            if (doc != null) x.cpfCnpj = doc.trim();
            String nome = tag(dest, "xNome");
            if (nome != null) x.nome = desescapar(nome.trim());
        }
        String tot = tag(xml, "ICMSTot");
        String vnf = tot == null ? null : tag(tot, "vNF");
        if (vnf != null) {
            try { x.valor = new BigDecimal(vnf.trim()); } catch (NumberFormatException ignorado) { }
        }
        String dh = tag(xml, "dhEmi");
        if (dh != null && dh.length() >= 19) {
            try { x.data = Timestamp.valueOf(java.time.LocalDateTime.parse(dh.substring(0, 19))); } catch (Exception ignorado) { }
        }
        if (x.situacao == Situacao.AUTORIZADA && (x.motivo.contains("539")
                || x.motivo.toUpperCase(java.util.Locale.ROOT).contains("DUPLICIDADE"))) {
            x.motivo = "Autorizado o uso da NF-e";
        }
    }

    private static String lerXml(String chave) {
        String sufixo = "65".equals(chave.substring(20, 22)) ? "nfce" : "nfe";
        List<java.io.File> candidatos = new ArrayList<>();
        java.io.File f = email.EnvioEmail.xmlFiscal(chave, sufixo);
        if (f != null) candidatos.add(f);
        try {
            fiscal.ConfigFiscal.carregar();
            candidatos.add(new java.io.File(new java.io.File(new java.io.File(fiscal.ConfigFiscal.PASTA_NFCE, chave.substring(6, 20)), "xml"),
                    chave + "-" + sufixo + ".xml"));
        } catch (Throwable ignorado) { }
        for (java.io.File a : candidatos) {
            try {
                if (a.isFile()) return new String(java.nio.file.Files.readAllBytes(a.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception ignorado) { }
        }
        return null;
    }

    private static String tag(String xml, String nome) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(?:\\w+:)?" + nome + "(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?" + nome + ">",
                java.util.regex.Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    private static String desescapar(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    private List<Linha> buracos(Connection c, Secao s, int menor, int maior,
                                List<InutilizacaoRepository.Inutilizacao> inut) throws SQLException {
        List<Linha> l = new ArrayList<>();
        if (maior - menor > 2_000_000) return l;   // faixa absurda: nao calcula
        Set<Integer> usados = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT NUMERO FROM nfce_notas WHERE MODELO=? AND SERIE=? AND NUMERO BETWEEN ? AND ?")) {
            ps.setString(1, s.modelo);
            ps.setInt(2, s.serie);
            ps.setInt(3, menor);
            ps.setInt(4, maior);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) usados.add(rs.getInt(1)); }
        }
        int inicio = -1;
        for (int n = menor; n <= maior + 1; n++) {
            boolean livre = n <= maior && !usados.contains(n) && !inutilizado(inut, s.modelo, s.serie, n);
            if (livre && inicio < 0) inicio = n;
            if (!livre && inicio >= 0) {
                Linha x = new Linha();
                x.modelo = s.modelo;
                x.serie = s.serie;
                x.numeroInicial = inicio;
                x.numeroFinal = n - 1;
                x.situacao = Situacao.SEM_NOTA;
                x.status = "SEM NOTA";
                x.motivo = "Nenhuma nota com este número no sistema. Se não for usado, inutilizar na SEFAZ.";
                l.add(x);
                inicio = -1;
            }
        }
        return l;
    }

    // =====================================================================
    private static String chave(String modelo, int serie) { return modelo + "/" + serie; }

    private static Secao secao(Map<String, Secao> m, String modelo, int serie) {
        return m.computeIfAbsent(chave(modelo, serie), k -> {
            Secao s = new Secao();
            s.modelo = modelo;
            s.serie = serie;
            return s;
        });
    }

    private static boolean coberto(List<Linha> faixas, int n) {
        for (Linha f : faixas) if (n >= f.numeroInicial && n <= f.numeroFinal) return true;
        return false;
    }

    private static boolean inutilizado(List<InutilizacaoRepository.Inutilizacao> l, String modelo, int serie, int n) {
        for (InutilizacaoRepository.Inutilizacao u : l) {
            if (u.serie == serie && u.modelo.equals(modelo) && n >= u.numeroInicial && n <= u.numeroFinal) return true;
        }
        return false;
    }

    private static int ultimoControle(Connection c, String modelo, int serie) {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT ULTIMO_NUMERO FROM controle_numeracao WHERE MODELO=? AND SERIE=?")) {
            ps.setString(1, modelo);
            ps.setInt(2, serie);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean colunaExiste(Connection c, String tabela, String coluna) {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, tabela);
            ps.setString(2, coluna);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        } catch (Exception e) {
            return false;
        }
    }
}
