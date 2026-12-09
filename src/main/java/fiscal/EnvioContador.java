package fiscal;

import java.io.File;
import java.net.InetAddress;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * ============================================================================
 *  1.12.0 - AGENTE DE ENVIO AO RESPONSAVEL FISCAL (contador)
 * ============================================================================
 *  No 1o dia util depois que o mes fecha, quando o primeiro usuario entra no sistema, o agente:
 *   1. confere se a pasta FISCAL (PASTA_FISCAL: unidade mapeada / caminho de rede) esta acessivel;
 *   2. reserva o mes no banco (tabela fiscal_envio_mes, com trava): so UM computador envia;
 *   3. monta o ZIP dos XMLs do mes (pasta local + pasta FISCAL de todos os caixas) e dois relatorios
 *      analiticos em PDF (notas emitidas e canceladas): NF-e (modelo 55) e NFC-e (modelo 65);
 *   4. manda tudo por e-mail para o Responsavel fiscal (Configuracao do Emitente > aba Responsavel fiscal);
 *   5. grava o historico (fiscal_envio_historico) e marca o mes como ENVIADO.
 *  Os outros computadores veem o mes ENVIADO e nao enviam de novo.
 *  Central dos Agentes: "Enviar agora" (qualquer mes), "Enviar novamente" (mes ja enviado) e "Historico".
 *
 *  Configuracao no emitente.properties deste computador:
 *    RESP_FISCAL_NOME, RESP_FISCAL_EMAIL (vazio = "E-mail do contador" da Configuracao de E-mail),
 *    RESP_FISCAL_COPIA, RESP_FISCAL_FONE, RESP_FISCAL_AUTOMATICO (SIM/NAO),
 *    RESP_FISCAL_DESDE (AAAAMM: primeiro mes que o envio automatico manda; gravado ao ligar)
 * ============================================================================
 */
public final class EnvioContador {

    private EnvioContador() { }

    /** Trava de outro computador parada ha mais que isso e considerada abandonada. */
    public static final int TRAVA_MINUTOS = 30;

    // =====================================================================
    // CONFIGURACAO (emitente.properties)
    // =====================================================================
    public static final class Config {
        public String nome = "", email = "", copia = "", fone = "";
        public boolean automatico;
        /** AAAAMM; 0 = sem limite. */
        public int desde;

        public static Config carregar() {
            Properties p = ArquivoEmitente.lerSeExistir();
            Config c = new Config();
            c.nome = p.getProperty("RESP_FISCAL_NOME", "").trim();
            c.email = p.getProperty("RESP_FISCAL_EMAIL", "").trim();
            c.copia = p.getProperty("RESP_FISCAL_COPIA", "").trim();
            c.fone = p.getProperty("RESP_FISCAL_FONE", "").trim();
            String a = p.getProperty("RESP_FISCAL_AUTOMATICO", "").trim().toUpperCase();
            c.automatico = a.startsWith("S");
            try { c.desde = Integer.parseInt(p.getProperty("RESP_FISCAL_DESDE", "0").trim()); } catch (Exception e) { c.desde = 0; }
            return c;
        }

        /** E-mail do Responsavel fiscal; vazio = "E-mail do contador" da Configuracao de E-mail. */
        public String destinatario() {
            return !email.isEmpty() ? email : emailContadorDoSistema();
        }
    }

    /** "E-mail do contador" da Configuracao de E-mail (banco). */
    static String emailContadorDoSistema() {
        try { return email.ConfigEmail.carregar().emailContador.trim(); } catch (Exception e) { return ""; }
    }

    /** Liga / desliga o envio automatico (grava no emitente.properties). Ao ligar, o primeiro mes e o atual. */
    public static void definirAutomatico(boolean ligar) throws Exception {
        java.util.Map<String, String> v = new java.util.LinkedHashMap<>();
        v.put("RESP_FISCAL_AUTOMATICO", ligar ? "SIM" : "NAO");
        if (ligar && Config.carregar().desde <= 0) v.put("RESP_FISCAL_DESDE", String.valueOf(anoMes(LocalDate.now())));
        ArquivoEmitente.gravar(v);
    }

    // =====================================================================
    // RESULTADO
    // =====================================================================
    public static final class Resultado {
        public int anoMes;
        public boolean ok;
        /** ENVIADO, ERRO, PASTA_FORA, IGNORADO (ja enviado / outro computador enviando). */
        public String situacao = "";
        public String mensagem = "";
        public String para = "";
        public int xmls, nfe, nfce, eventos, emails, anexos;
        public long bytes;
        public java.util.Date quando = new java.util.Date();
        public File pasta;
        public final List<String> faltando = new ArrayList<>();

        public String resumo() {
            if (!ok) return mesTxt(anoMes) + ": " + mensagem;
            return mesTxt(anoMes) + " enviado às " + new SimpleDateFormat("HH:mm").format(quando) + " para " + para + ": "
                    + xmls + " XML(s) (" + nfe + " NF-e, " + nfce + " NFC-e, " + eventos + " evento(s)) + 2 relatório(s)"
                    + (emails > 1 ? " em " + emails + " e-mails" : "") + ".";
        }
    }

    // =====================================================================
    // BANCO
    // =====================================================================
    private static volatile boolean estruturaOk;
    /** Data formatada no proprio banco (o driver JDBC deste sistema desloca o fuso ao ler DATETIME). */
    private static final String DATA_TXT = "DATE_FORMAT(X, '%d/%m/%Y %H:%i')";

    static void garantirEstrutura(Connection c) throws Exception {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS fiscal_envio_mes ("
                    + " ANO_MES INT PRIMARY KEY, SITUACAO VARCHAR(12) NOT NULL DEFAULT 'PENDENTE',"
                    + " TRAVA_PC VARCHAR(80), TRAVA_USUARIO VARCHAR(60), TRAVA_INICIO DATETIME,"
                    + " ENVIADO_EM DATETIME, ENVIADO_POR VARCHAR(60), COMPUTADOR VARCHAR(80), PARA VARCHAR(500),"
                    + " ARQUIVOS INT, ULTIMO_ERRO VARCHAR(500)) ENGINE=InnoDB");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS fiscal_envio_historico ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, ANO_MES INT NOT NULL, DATA DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " TIPO VARCHAR(12), USUARIO VARCHAR(60), COMPUTADOR VARCHAR(80), PARA VARCHAR(500),"
                    + " ARQUIVOS INT, NFE INT, NFCE INT, EVENTOS INT, EMAILS INT, TAMANHO_KB INT,"
                    + " SITUACAO VARCHAR(20), DETALHE VARCHAR(1000), INDEX idx_envio_mes (ANO_MES)) ENGINE=InnoDB");
        }
        estruturaOk = true;
    }

    /** Situacao de um mes: {SITUACAO, texto para a tela}. SITUACAO vazia = nunca tentou. */
    public static String[] situacao(int anoMes) {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT SITUACAO, " + DATA_TXT.replace("X", "ENVIADO_EM") + ", ENVIADO_POR, COMPUTADOR, PARA, ARQUIVOS,"
                    + " TRAVA_PC, TIMESTAMPDIFF(MINUTE, TRAVA_INICIO, NOW()) FROM fiscal_envio_mes WHERE ANO_MES = ?")) {
                ps.setInt(1, anoMes);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return new String[]{"", "ainda não enviado"};
                    String s = nv(rs.getString(1));
                    String em = rs.getString(2);
                    String enviado = em == null ? "" : "enviado em " + em
                            + " por " + nv(rs.getString(3)) + " (" + nv(rs.getString(4)) + ") para " + nv(rs.getString(5))
                            + " - " + rs.getInt(6) + " arquivo(s)";
                    if ("ENVIANDO".equals(s) && rs.getInt(8) < TRAVA_MINUTOS) {
                        return new String[]{s, "sendo enviado agora pelo computador " + nv(rs.getString(7))};
                    }
                    if (em != null) return new String[]{"ENVIADO", enviado};
                    return new String[]{s, "ainda não enviado" + ("ERRO".equals(s) ? " (a última tentativa falhou)" : "")};
                }
            }
        } catch (Exception e) {
            return new String[]{"?", "não foi possível consultar o banco: " + e.getMessage()};
        }
    }

    /**
     * Reserva o mes para ESTE computador (trava no banco: SELECT ... FOR UPDATE).
     * @return null se reservou; senao o motivo (ja enviado / outro computador enviando)
     */
    static String reservar(int anoMes, boolean forcar, String usuario, String pc) throws Exception {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fiscal_envio_mes (ANO_MES, SITUACAO) VALUES (?, 'PENDENTE')")) {
                ps.setInt(1, anoMes);
                ps.executeUpdate();
            }
            c.setAutoCommit(false);
            try {
                String motivo = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT SITUACAO, " + DATA_TXT.replace("X", "ENVIADO_EM") + ", ENVIADO_POR, COMPUTADOR, TRAVA_PC,"
                        + " TIMESTAMPDIFF(MINUTE, TRAVA_INICIO, NOW()) FROM fiscal_envio_mes WHERE ANO_MES = ? FOR UPDATE")) {
                    ps.setInt(1, anoMes);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        String s = nv(rs.getString(1));
                        if ("ENVIANDO".equals(s) && rs.getInt(6) < TRAVA_MINUTOS) {
                            motivo = mesTxt(anoMes) + " está sendo enviado agora pelo computador " + nv(rs.getString(5)) + ".";
                        } else if (!forcar && rs.getString(2) != null) {
                            motivo = mesTxt(anoMes) + " já foi enviado em " + rs.getString(2) + " por "
                                    + nv(rs.getString(3)) + " (" + nv(rs.getString(4)) + ").";
                        }
                    }
                }
                if (motivo == null) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fiscal_envio_mes SET SITUACAO = 'ENVIANDO', TRAVA_PC = ?,"
                            + " TRAVA_USUARIO = ?, TRAVA_INICIO = NOW() WHERE ANO_MES = ?")) {
                        ps.setString(1, corta(pc, 80));
                        ps.setString(2, corta(usuario, 60));
                        ps.setInt(3, anoMes);
                        ps.executeUpdate();
                    }
                }
                c.commit();
                return motivo;
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void concluir(Resultado r, String usuario, String pc) {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            if (r.ok) {
                try (PreparedStatement ps = c.prepareStatement("UPDATE fiscal_envio_mes SET SITUACAO = 'ENVIADO', ENVIADO_EM = NOW(),"
                        + " ENVIADO_POR = ?, COMPUTADOR = ?, PARA = ?, ARQUIVOS = ?, ULTIMO_ERRO = NULL, TRAVA_INICIO = NULL WHERE ANO_MES = ?")) {
                    ps.setString(1, corta(usuario, 60));
                    ps.setString(2, corta(pc, 80));
                    ps.setString(3, corta(r.para, 500));
                    ps.setInt(4, r.xmls);
                    ps.setInt(5, r.anoMes);
                    ps.executeUpdate();
                }
            } else {
                // falhou: se o mes ja tinha sido enviado antes, continua ENVIADO (o reenvio e que falhou)
                try (PreparedStatement ps = c.prepareStatement("UPDATE fiscal_envio_mes SET SITUACAO = IF(ENVIADO_EM IS NULL, 'ERRO', 'ENVIADO'),"
                        + " ULTIMO_ERRO = ?, TRAVA_INICIO = NULL WHERE ANO_MES = ?")) {
                    ps.setString(1, corta(r.mensagem, 500));
                    ps.setInt(2, r.anoMes);
                    ps.executeUpdate();
                }
            }
        } catch (Exception e) {
            System.err.println("[EnvioContador] situacao do mes nao gravada: " + e.getMessage());
        }
    }

    private static void historico(Resultado r, String tipo, String usuario, String pc) {
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO fiscal_envio_historico (ANO_MES, TIPO, USUARIO, COMPUTADOR, PARA,"
                    + " ARQUIVOS, NFE, NFCE, EVENTOS, EMAILS, TAMANHO_KB, SITUACAO, DETALHE) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                ps.setInt(1, r.anoMes);
                ps.setString(2, tipo);
                ps.setString(3, corta(usuario, 60));
                ps.setString(4, corta(pc, 80));
                ps.setString(5, corta(r.para, 500));
                ps.setInt(6, r.xmls);
                ps.setInt(7, r.nfe);
                ps.setInt(8, r.nfce);
                ps.setInt(9, r.eventos);
                ps.setInt(10, r.emails);
                ps.setInt(11, (int) (r.bytes / 1024));
                ps.setString(12, r.situacao);
                ps.setString(13, corta(r.ok ? (r.faltando.isEmpty() ? "" : r.faltando.size() + " nota(s) autorizada(s) sem XML; ")
                        + (r.pasta == null ? "" : "cópia em " + r.pasta) : r.mensagem, 1000));
                ps.executeUpdate();
            }
        } catch (Exception e) {
            System.err.println("[EnvioContador] historico nao gravado: " + e.getMessage());
        }
    }

    /** Linhas do historico (mais novas primeiro): data, mes, tipo, usuario, computador, para, arquivos, e-mails, situacao, detalhe. */
    public static List<Object[]> listarHistorico(int limite) throws Exception {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT " + DATA_TXT.replace("X", "DATA") + ", ANO_MES, TIPO, USUARIO, COMPUTADOR, PARA, ARQUIVOS, EMAILS,"
                    + " SITUACAO, DETALHE FROM fiscal_envio_historico ORDER BY ID DESC LIMIT ?")) {
                ps.setInt(1, limite);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        l.add(new Object[]{nv(rs.getString(1)), mesTxt(rs.getInt(2)), nv(rs.getString(3)), nv(rs.getString(4)),
                                nv(rs.getString(5)), nv(rs.getString(6)), rs.getInt(7), rs.getInt(8), nv(rs.getString(9)), nv(rs.getString(10))});
                    }
                }
            }
        }
        return l;
    }

    /** Meses ja enviados (AAAAMM, mais novos primeiro). */
    public static List<Integer> mesesEnviados() throws Exception {
        List<Integer> l = new ArrayList<>();
        try (Connection c = util.Conexao.getConexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT ANO_MES FROM fiscal_envio_mes WHERE ENVIADO_EM IS NOT NULL ORDER BY ANO_MES DESC");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) l.add(rs.getInt(1));
            }
        }
        return l;
    }

    // ---- resumo para a Central dos Agentes (consultado fora da tela, para nao travar)
    private static volatile String ultimoResumo = "Consultando...";

    public static String ultimoResumo() { return ultimoResumo; }

    public static void atualizarResumo() {
        new Thread(() -> {
            try {
                int ref = anoMes(LocalDate.now().minusMonths(1));
                String[] s = situacao(ref);
                List<Object[]> h = listarHistorico(1);
                String ult = h.isEmpty() ? "" : "   |   Último registro: " + h.get(0)[0] + " - " + h.get(0)[1] + " " + h.get(0)[8]
                        + ("ENVIADO".equals(h.get(0)[8]) ? " (" + h.get(0)[6] + " arquivo(s))" : "");
                ultimoResumo = mesTxt(ref) + ": " + s[1] + ult;
            } catch (Exception e) {
                ultimoResumo = "Não foi possível consultar: " + e.getMessage();
            }
        }, "envio-contador-resumo").start();
    }

    // =====================================================================
    // ENVIO
    // =====================================================================

    /**
     * Envia os arquivos fiscais do mes ao Responsavel fiscal.
     * @param tipo    AUTOMATICO, MANUAL (Enviar agora) ou REENVIO (Enviar novamente)
     * @param forcar  true = envia mesmo se o mes ja foi enviado
     * @param log     andamento (pode ser null)
     */
    public static Resultado enviar(int anoMes, String tipo, boolean forcar, String usuario, Consumer<String> log) {
        Consumer<String> lg = log == null ? s -> { } : log;
        String quem = usuario == null || usuario.trim().isEmpty() ? "AGENTE" : usuario.trim();
        String pc = computador();
        Resultado r = new Resultado();
        r.anoMes = anoMes;
        boolean reservado = false;
        try {
            // ---- configuracao
            ConfigFiscal.carregar();
            Config cfg = Config.carregar();
            email.ConfigEmail em = email.ConfigEmail.carregar();
            if (!em.configurado()) throw new Exception("O e-mail do sistema não está configurado (Cadastros > Configuração de E-mail).");
            r.para = cfg.destinatario();
            if (r.para.isEmpty()) {
                throw new Exception("Informe o e-mail do Responsável fiscal (Configuração Fiscal do Emitente > aba Responsável fiscal).");
            }

            // ---- pasta FISCAL (unidade mapeada / caminho de rede)
            lg.accept("Conferindo a pasta FISCAL...");
            String servidor = XmlMensal.baseServidor();
            if (!servidor.isEmpty() && !XmlMensal.servidorDisponivel()) {
                r.situacao = "PASTA_FORA";
                throw new Exception("A pasta FISCAL (" + servidor + ") não está acessível neste computador: a unidade não está mapeada"
                        + " ou a rede está fora. Mapeie a unidade e tente de novo.");
            }
            lg.accept("Pasta FISCAL OK: " + (servidor.isEmpty() ? XmlMensal.baseLocal() + " (local)" : servidor));

            // ---- trava: so um computador envia
            String motivo = reservar(anoMes, forcar, quem, pc);
            if (motivo != null) {
                r.situacao = "IGNORADO";
                r.mensagem = motivo;
                lg.accept(motivo);
                return r;
            }
            reservado = true;

            // ---- leva para a pasta FISCAL o que ficou so no local
            int[] pend = XmlMensal.enviarPendentes(null);
            if (pend != null && pend[0] > 0) lg.accept(pend[0] + " XML(s) que estavam só neste computador foram para a pasta FISCAL.");
            XmlMensal.organizarExistentes();

            // ---- pasta de saida: FISCAL/CNPJ/AAAA/MM/ENVIO_CONTADOR
            String cnpj = ConfigFiscal.CNPJ_EMITENTE;
            Path saida = Paths.get(XmlMensal.baseEmUso(), cnpj, String.valueOf(anoMes / 100), String.format("%02d", anoMes % 100), "ENVIO_CONTADOR");
            File dir = saida.toFile();
            if (!dir.isDirectory() && !dir.mkdirs()) {
                dir = new File(System.getProperty("java.io.tmpdir"), "envio_contador_" + anoMes);
                dir.mkdirs();
            }
            r.pasta = dir;

            // ---- ZIP
            lg.accept("Montando o ZIP dos XMLs de " + mesTxt(anoMes) + "...");
            ExportarXmlZip.Opcoes o = opcoes(anoMes);
            ExportarXmlZip.Resultado z = ExportarXmlZip.gerar(o, new File(dir, ExportarXmlZip.nomeSugerido(o)));
            r.nfe = z.nfe;
            r.nfce = z.nfce;
            r.eventos = z.cancelamentos + z.cce + z.inutilizacoes;
            r.xmls = z.total();
            r.faltando.addAll(z.faltando);
            lg.accept("ZIP: " + z.resumo());

            // ---- relatorios analiticos
            lg.accept("Gerando os relatórios analíticos (NF-e e NFC-e)...");
            File pdf55 = relatorio(anoMes, "55", dir, quem);
            File pdf65 = relatorio(anoMes, "65", dir, quem);
            // 1.13.1: NFS-e (notas de servico): ZIP dos XMLs + relatorio analitico
            nfse.NfseContador.Resultado ns = nfse.NfseContador.gerar(anoMes, ConfigFiscal.CNPJ_EMITENTE, dir);
            File pdfSe = ns.vazio() ? null : relatorio(anoMes, "SE", dir, quem);
            if (!ns.vazio()) lg.accept("NFS-e: " + ns.autorizadas + " autorizada(s), " + ns.canceladas + " cancelada(s), " + ns.xmls + " XML(s).");
            long tamSe = ns.vazio() ? 0 : ns.zip.length() + pdfSe.length();

            // ---- e-mails (se passar do limite, um ZIP para NF-e + eventos e outro para NFC-e)
            List<List<File>> partes = new ArrayList<>();
            long limite = email.ServicoEmail.LIMITE_ANEXOS;
            if (z.zip.length() + pdf55.length() + pdf65.length() + tamSe <= limite) {
                partes.add(ns.vazio() ? lista(pdf55, pdf65, z.zip) : lista(pdf55, pdf65, pdfSe, z.zip, ns.zip));
            } else {
                lg.accept("O ZIP tem " + mb(z.zip.length()) + ": vai em dois e-mails (NF-e e NFC-e).");
                ExportarXmlZip.Opcoes a = opcoes(anoMes);
                a.nfce = false;
                File za = ExportarXmlZip.gerar(a, new File(dir, "XML_" + cnpj + "_" + anoMes + "_NFe_eventos.zip")).zip;
                ExportarXmlZip.Opcoes b = opcoes(anoMes);
                b.nfe = false; b.cancelamentos = false; b.cce = false; b.inutilizacoes = false;
                File zb = ExportarXmlZip.gerar(b, new File(dir, "XML_" + cnpj + "_" + anoMes + "_NFCe.zip")).zip;
                partes.add(ns.vazio() ? lista(pdf55, pdf65, za) : lista(pdf55, pdf65, pdfSe, za, ns.zip));
                partes.add(lista(zb));
                for (List<File> p : partes) {
                    long t = 0;
                    for (File f : p) t += f.length();
                    if (t > limite) {
                        throw new Exception("Os arquivos passam do limite do e-mail (cerca de 18 MB) mesmo divididos. "
                                + "Eles ficaram em " + dir + " para enviar de outro jeito.");
                    }
                }
            }
            String assuntoBase = "Arquivos fiscais " + mesTxt(anoMes) + " - " + ConfigFiscal.NOME_EMITENTE + " - CNPJ " + cnpjTxt(cnpj);
            for (int i = 0; i < partes.size(); i++) {
                List<File> anexos = partes.get(i);
                String assunto = assuntoBase + (partes.size() > 1 ? " (parte " + (i + 1) + " de " + partes.size() + ")" : "");
                lg.accept("Enviando e-mail" + (partes.size() > 1 ? " " + (i + 1) + " de " + partes.size() : "") + " para " + r.para + "...");
                StringBuilder nomes = new StringBuilder();
                for (File f : anexos) {
                    nomes.append(nomes.length() == 0 ? "" : ", ").append(f.getName());
                    r.bytes += f.length();
                }
                try {
                    email.ServicoEmail.enviar(em, r.para, cfg.copia, assunto, corpo(cfg, anoMes, z, partes.size(), i), anexos);
                    email.ConfigEmail.registrar("FISCAL:" + quem, email.ConfigEmail.Tipo.RELATORIO, "Arquivos fiscais " + mesTxt(anoMes),
                            "", r.para, assunto, nomes.toString(), true, null);
                } catch (Exception e) {
                    email.ConfigEmail.registrar("FISCAL:" + quem, email.ConfigEmail.Tipo.RELATORIO, "Arquivos fiscais " + mesTxt(anoMes),
                            "", r.para, assunto, nomes.toString(), false, email.ServicoEmail.explicar(e));
                    throw new Exception(email.ServicoEmail.explicar(e), e);
                }
                r.emails++;
                r.anexos += anexos.size();
            }
            r.ok = true;
            r.situacao = "ENVIADO";
            r.quando = new java.util.Date();
            r.mensagem = r.resumo();
            lg.accept(r.mensagem);
        } catch (Throwable t) {
            r.ok = false;
            if (r.situacao.isEmpty() || "ENVIADO".equals(r.situacao)) r.situacao = "ERRO";
            r.mensagem = t.getMessage() == null ? t.toString() : t.getMessage();
            lg.accept("ERRO: " + r.mensagem);
        }
        if (reservado) concluir(r, quem, pc);
        if (!"IGNORADO".equals(r.situacao)) historico(r, tipo, quem, pc);
        atualizarResumo();
        return r;
    }

    private static ExportarXmlZip.Opcoes opcoes(int anoMes) {
        ExportarXmlZip.Opcoes o = new ExportarXmlZip.Opcoes();
        o.anoMesIni = anoMes;
        o.anoMesFim = anoMes;
        o.incluirPastaFiscal = true;
        return o;
    }

    private static File relatorio(int anoMes, String modelo, File dir, String usuario) throws Exception {
        relatoriofiscal.RelatorioFiscalRepository.Filtro f = new relatoriofiscal.RelatorioFiscalRepository.Filtro();
        f.dataInicial = LocalDate.of(anoMes / 100, anoMes % 100, 1);
        f.dataFinal = f.dataInicial.withDayOfMonth(f.dataInicial.lengthOfMonth());
        f.modelo = modelo;
        f.cnpj = ConfigFiscal.CNPJ_EMITENTE;
        f.listarNaoAutorizadas = false;   // lista as emitidas e as canceladas (rejeitadas / pendentes nao)
        f.listarSemNota = false;
        relatoriofiscal.RelatorioFiscalRepository.Resultado res = new relatoriofiscal.RelatorioFiscalRepository().consultar(f);
        relatoriofiscal.RelatorioFiscalPdf.Emitente emit = new relatoriofiscal.RelatorioFiscalPdf.Emitente();
        emit.nome = nv(ConfigFiscal.NOME_EMITENTE);
        emit.cnpj = nv(ConfigFiscal.CNPJ_EMITENTE);
        emit.ie = nv(ConfigFiscal.IE_EMITENTE);
        emit.ambiente = "1".equals(ConfigFiscal.AMBIENTE) ? "PRODUÇÃO" : "HOMOLOGAÇÃO (teste)";
        relatoriofiscal.RelatorioFiscalPdf pdf = new relatoriofiscal.RelatorioFiscalPdf();
        pdf.sintetico = false;   // analitico: nota a nota
        boolean nfe = "55".equals(modelo), se = "SE".equals(modelo);
        pdf.titulo = "RELATÓRIO FISCAL ANALÍTICO - " + (se ? "NFS-e (notas de serviço)" : nfe ? "NF-e (modelo 55)" : "NFC-e (modelo 65)");
        File destino = new File(dir, "Relatorio_Analitico_" + (se ? "NFSe_" : nfe ? "NFe_55_" : "NFCe_65_") + anoMes + ".pdf");
        pdf.gerar(res, emit, usuario, destino);
        return destino;
    }

    private static String corpo(Config cfg, int anoMes, ExportarXmlZip.Resultado z, int partes, int parte) {
        StringBuilder s = new StringBuilder();
        s.append("Olá").append(cfg.nome.isEmpty() ? "" : " " + cfg.nome).append(",\n\n");
        if (parte == 0) {
            s.append("Seguem os arquivos fiscais de ").append(mesTxt(anoMes)).append(" da empresa ").append(ConfigFiscal.NOME_EMITENTE)
                    .append(" (CNPJ ").append(cnpjTxt(ConfigFiscal.CNPJ_EMITENTE)).append("):\n\n");
            s.append("- ZIP com os XMLs: ").append(z.nfe).append(" NF-e, ").append(z.nfce).append(" NFC-e, ")
                    .append(z.cancelamentos).append(" cancelamento(s), ").append(z.cce).append(" carta(s) de correção e ")
                    .append(z.inutilizacoes).append(" inutilização(ões);\n");
            s.append("- Relatório analítico das NF-e (modelo 55) em PDF, nota a nota (emitidas e canceladas);\n");
            s.append("- Relatório analítico das NFC-e (modelo 65) em PDF, nota a nota (emitidas e canceladas).\n");
            s.append("- NFS-e (notas de serviço), quando houver: ZIP próprio com os XMLs e relatório analítico em PDF.\n");
            if (partes > 1) s.append("\nOs XMLs foram divididos em ").append(partes).append(" e-mails por causa do tamanho.\n");
            if (!z.faltando.isEmpty()) {
                s.append("\nATENÇÃO: ").append(z.faltando.size())
                        .append(" nota(s) autorizada(s) no sistema não tinham o XML na pasta (a lista está no RESUMO.txt do ZIP).\n");
            }
            if (!"1".equals(ConfigFiscal.AMBIENTE)) s.append("\n(Ambiente de HOMOLOGAÇÃO - notas de teste, sem valor fiscal.)\n");
        } else {
            s.append("Parte ").append(parte + 1).append(" de ").append(partes).append(" dos arquivos fiscais de ").append(mesTxt(anoMes))
                    .append(": XMLs das NFC-e.\n");
        }
        s.append("\nE-mail enviado automaticamente pelo NewSystem.");
        return s.toString();
    }

    // =====================================================================
    // AGENTE AUTOMATICO (ao entrar no sistema e de hora em hora)
    // =====================================================================
    private static ScheduledExecutorService agenda;
    private static volatile boolean executando;
    private static final java.util.Set<String> avisados = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /** Chamado ao abrir o sistema: confere 30 s depois de entrar e depois de hora em hora. */
    public static synchronized void iniciarAoEntrar(java.awt.Window dono) {
        atualizarResumo();
        if (agenda != null) return;
        agenda = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "agente-envio-contador");
            t.setDaemon(true);
            return t;
        });
        agenda.scheduleWithFixedDelay(() -> {
            try {
                verificarAutomatico(dono);
            } catch (Throwable t) {
                System.err.println("[EnvioContador] " + t.getMessage());
            }
        }, 30, 3600, TimeUnit.SECONDS);
    }

    /** true se o envio automatico esta ligado neste computador. */
    public static boolean automaticoLigado() {
        return Config.carregar().automatico;
    }

    /** Mes de referencia que o automatico enviaria hoje (mes anterior), ou 0 se ainda nao chegou o 1o dia util. */
    public static int mesParaEnviarHoje(LocalDate hoje) {
        if (hoje.isBefore(primeiroDiaUtil(hoje.getYear(), hoje.getMonthValue()))) return 0;
        return anoMes(hoje.minusMonths(1));
    }

    /** 1o dia util do mes: primeiro dia de segunda a sexta (feriados nao sao considerados). */
    public static LocalDate primeiroDiaUtil(int ano, int mes) {
        LocalDate d = LocalDate.of(ano, mes, 1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.plusDays(1);
        return d;
    }

    static void verificarAutomatico(java.awt.Window dono) {
        if (executando) return;
        Config cfg = Config.carregar();
        if (!cfg.automatico) return;
        int ref = mesParaEnviarHoje(LocalDate.now());
        if (ref == 0 || (cfg.desde > 0 && ref < cfg.desde)) return;
        String[] s = situacao(ref);
        if ("ENVIADO".equals(s[0]) || "ENVIANDO".equals(s[0]) || "?".equals(s[0])) return;

        // pasta fora / e-mail sem configurar: avisa uma vez por sessao e tenta de novo na proxima hora / proximo login
        String servidor = XmlMensal.baseServidor();
        String problema = null;
        if (!servidor.isEmpty() && !XmlMensal.servidorDisponivel()) problema = "PASTA";
        else if (!email.EmailAutomatico.configurado()) problema = "EMAIL";
        else if (cfg.destinatario().isEmpty()) problema = "DESTINO";
        if (problema != null && !avisados.add(problema + ref)) return;

        executando = true;
        try {
            String usuario;
            try { usuario = visao.AutorizacaoAdmin.usuarioLogado(); } catch (Throwable t) { usuario = null; }
            JanelaEnvioContador.executar(dono, ref, "AUTOMATICO", false, usuario == null ? "AGENTE" : usuario, true);
        } finally {
            executando = false;
        }
    }

    // =====================================================================
    // UTEIS
    // =====================================================================
    public static int anoMes(LocalDate d) { return d.getYear() * 100 + d.getMonthValue(); }

    public static String mesTxt(int anoMes) { return String.format("%02d/%04d", anoMes % 100, anoMes / 100); }

    public static String computador() {
        String n = System.getenv("COMPUTERNAME");
        if (n == null || n.trim().isEmpty()) {
            try { n = InetAddress.getLocalHost().getHostName(); } catch (Exception e) { n = "?"; }
        }
        return n.trim();
    }

    private static List<File> lista(File... fs) {
        List<File> l = new ArrayList<>();
        for (File f : fs) l.add(f);
        return l;
    }

    private static String mb(long b) { return String.format("%.1f MB", b / 1024.0 / 1024.0); }

    private static String cnpjTxt(String c) {
        if (c == null || c.length() != 14) return nv(c);
        return c.substring(0, 2) + "." + c.substring(2, 5) + "." + c.substring(5, 8) + "/" + c.substring(8, 12) + "-" + c.substring(12);
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }

    private static String corta(String s, int n) {
        if (s == null) return null;
        return s.length() > n ? s.substring(0, n) : s;
    }
}
