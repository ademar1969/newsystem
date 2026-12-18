package numeracao;

import fiscal.ConfigFiscal;
import fiscal.RetornoNfce;
import fiscal.sefaz.SefazNfeClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AGENTE DE SEQUENCIA DAS NOTAS (NF-e 55 / NFC-e 65)
 * ==================================================
 * Confere, de tempos em tempos, se a numeracao esta pulando e resolve as notas que ficaram
 * PENDENTE / SEM_RESPOSTA / VERIFICAR (o sistema pula esses numeros na proxima emissao).
 *
 * Para cada nota "presa" ha mais de MINUTOS_PENDENTE minutos, o agente pega a chave
 * (gravada no banco a cada envio, ou no XML enviado guardado na pasta) e CONSULTA A SEFAZ:
 *   - nao consta na SEFAZ (217)  -> REJEITADA: o numero volta a ser usado na proxima nota (fecha o buraco)
 *   - AUTORIZADA                 -> VERIFICAR + chave/protocolo + XML salvo + ALERTA
 *                                   (existe uma NF-e valida sem venda gravada: conferir / cancelar)
 *   - cancelada / denegada       -> CANCELADA / DENEGADA
 *   - SEFAZ sem resposta         -> tenta de novo no proximo ciclo
 *   - sem chave nenhuma          -> CONFERIR (precisa de alguem: liberar ou inutilizar)
 *
 * Buracos (numero que nao existe na nfce_notas, abaixo do ULTIMO_NUMERO) sao so mostrados:
 * reaproveitar ou inutilizar na SEFAZ e decisao do administrador (tela do agente).
 *
 * Varios computadores podem rodar o sistema: so UM verifica por vez (GET_LOCK do MySQL).
 * Tudo o que o agente faz fica na tabela agente_sequencia_log.
 */
public final class AgenteSequencia {

    public static final String ARQUIVO = "agente_sequencia.properties";
    private static final String TRAVA = "newsystem_agente_sequencia";

    private AgenteSequencia() { }

    // ==================================================================
    // CONFIGURACAO
    // ==================================================================

    public static final class Config {
        /** Roda sozinho enquanto o sistema estiver aberto. */
        public boolean automatico = true;
        /** De quantos em quantos minutos verifica. */
        public int intervaloMin = 15;
        /** So mexe em nota parada ha mais que isso (a tela pode estar tentando de novo). */
        public int minutosPendente = 30;
        /** Corrige sozinho o que e seguro (217 -> reaproveitar; autorizada -> VERIFICAR com chave). */
        public boolean corrigirSozinho = true;
        /** Quantos numeros para tras procurar buracos (evita varrer series enormes). */
        public int janelaBuracos = 5000;

        public static File arquivo() {
            File pasta;
            try { pasta = util.Conexao.pastaDoSistema(); } catch (Throwable t) { pasta = null; }
            if (pasta == null) pasta = new File(System.getProperty("user.dir"));
            return new File(pasta, ARQUIVO);
        }

        public static Config carregar() {
            Config c = new Config();
            File f = arquivo();
            if (!f.isFile()) return c;
            Properties p = new Properties();
            try (InputStream in = new FileInputStream(f)) { p.load(in); } catch (Exception e) { return c; }
            c.automatico = !"false".equalsIgnoreCase(p.getProperty("AUTOMATICO", "true").trim());
            c.corrigirSozinho = !"false".equalsIgnoreCase(p.getProperty("CORRIGIR_SOZINHO", "true").trim());
            c.intervaloMin = inteiro(p.getProperty("INTERVALO_MIN"), 15, 5, 1440);
            c.minutosPendente = inteiro(p.getProperty("MINUTOS_PENDENTE"), 30, 10, 10080);
            c.janelaBuracos = inteiro(p.getProperty("JANELA_BURACOS"), 5000, 100, 200000);
            return c;
        }

        public void salvar() throws Exception {
            Properties p = new Properties();
            p.setProperty("AUTOMATICO", String.valueOf(automatico));
            p.setProperty("CORRIGIR_SOZINHO", String.valueOf(corrigirSozinho));
            p.setProperty("INTERVALO_MIN", String.valueOf(intervaloMin));
            p.setProperty("MINUTOS_PENDENTE", String.valueOf(minutosPendente));
            p.setProperty("JANELA_BURACOS", String.valueOf(janelaBuracos));
            try (OutputStream out = new FileOutputStream(arquivo())) {
                p.store(out, "Agente de Sequencia das Notas");
            }
        }

        private static int inteiro(String s, int padrao, int min, int max) {
            try { return Math.max(min, Math.min(max, Integer.parseInt(s.trim()))); } catch (Exception e) { return padrao; }
        }
    }

    // ==================================================================
    // RESULTADO DA VERIFICACAO
    // ==================================================================

    public static final class Serie {
        public String modelo;
        public int serie;
        public int ultimoNumero;
        public int maiorAutorizado;
        public int maiorUsado;
        public int presas;
        public int buracos;
        public String documento() { return "55".equals(modelo) ? "NF-e" : "65".equals(modelo) ? "NFC-e" : "Modelo " + modelo; }
    }

    public static final class Problema {
        public static final String BURACO = "BURACO";
        public static final String CONFERIR = "CONFERIR";
        public static final String AUTORIZADA_SEM_VENDA = "AUTORIZADA_SEM_VENDA";
        public static final String AGUARDANDO = "AGUARDANDO";
        public static final String SEM_RESPOSTA = "SEFAZ_SEM_RESPOSTA";

        public String tipo;
        public String modelo;
        public int serie;
        public int numeroIni;
        public int numeroFim;
        public int idNota;
        public String status = "";
        public String chave = "";
        public String detalhe = "";

        public String documento() { return "55".equals(modelo) ? "NF-e" : "NFC-e"; }

        public String numeros() { return numeroFim > numeroIni ? numeroIni + " a " + numeroFim : String.valueOf(numeroIni); }

        public int quantidade() { return numeroFim - numeroIni + 1; }

        public String titulo() {
            switch (tipo) {
                case BURACO: return "Buraco na sequencia";
                case CONFERIR: return "Pendente sem chave - conferir";
                case AUTORIZADA_SEM_VENDA: return "AUTORIZADA na SEFAZ, sem venda gravada";
                case AGUARDANDO: return "Em transmissao (aguardando)";
                case SEM_RESPOSTA: return "SEFAZ sem resposta - tenta de novo";
                default: return tipo;
            }
        }
    }

    public static final class Relatorio {
        public final List<Serie> series = new ArrayList<>();
        public final List<Problema> problemas = new ArrayList<>();
        public final List<String> acoes = new ArrayList<>();
        public Date quando = new Date();
        public String aviso = "";
        /** Resultado da rotina "gerar XMLs que faltam" desta verificacao (null = nao rodou). */
        public ResultadoXml xml;

        public boolean temAlerta() {
            for (Problema p : problemas) {
                if (Problema.AUTORIZADA_SEM_VENDA.equals(p.tipo) || Problema.CONFERIR.equals(p.tipo)) return true;
            }
            return false;
        }
    }

    // ==================================================================
    // LOG
    // ==================================================================

    private static final LinkedList<String> LOG = new LinkedList<>();
    private static final List<Consumer<String>> OUVINTES = new CopyOnWriteArrayList<>();
    private static final List<Consumer<Relatorio>> OUVINTES_RELATORIO = new CopyOnWriteArrayList<>();
    private static volatile Relatorio ultimo;

    public static void log(String m) {
        String linha = new SimpleDateFormat("dd/MM HH:mm:ss").format(new Date()) + "  " + m;
        System.out.println("[Sequencia] " + linha);
        synchronized (LOG) {
            LOG.add(linha);
            while (LOG.size() > 500) LOG.removeFirst();
        }
        for (Consumer<String> o : OUVINTES) { try { o.accept(linha); } catch (Exception ignored) { } }
    }

    public static List<String> historico() { synchronized (LOG) { return new ArrayList<>(LOG); } }

    public static void ouvir(Consumer<String> o) { OUVINTES.add(o); }

    public static void pararDeOuvir(Consumer<String> o) { OUVINTES.remove(o); }

    /** Avisado a cada verificacao (a tela atualiza; o menu pode mostrar alerta). */
    public static void ouvirRelatorio(Consumer<Relatorio> o) { OUVINTES_RELATORIO.add(o); }

    public static void pararDeOuvirRelatorio(Consumer<Relatorio> o) { OUVINTES_RELATORIO.remove(o); }

    public static Relatorio ultimoRelatorio() { return ultimo; }

    // ==================================================================
    // AGENDAMENTO
    // ==================================================================

    private static ScheduledExecutorService agenda;
    private static ScheduledFuture<?> tarefa;

    /** Chamado ao abrir o sistema. */
    public static synchronized void iniciarSeConfigurado() {
        Config c = Config.carregar();
        if (c.automatico) iniciar(c);
    }

    public static synchronized void iniciar(Config c) {
        parar();
        if (agenda == null) {
            agenda = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "agente-sequencia");
                t.setDaemon(true);
                return t;
            });
        }
        // primeira verificacao 2 min depois de abrir (deixa o sistema subir)
        tarefa = agenda.scheduleWithFixedDelay(() -> {
            try {
                verificar(Config.carregar().corrigirSozinho, "AGENTE");
            } catch (Throwable t) {
                log("Erro na verificacao automatica: " + msg(t));
            }
        }, 2, c.intervaloMin, TimeUnit.MINUTES);
        log("Agente de sequencia ligado: verifica a cada " + c.intervaloMin + " min.");
    }

    public static synchronized void parar() {
        if (tarefa != null) {
            tarefa.cancel(false);
            tarefa = null;
            log("Agente de sequencia desligado.");
        }
    }

    public static synchronized boolean ligado() { return tarefa != null && !tarefa.isCancelled(); }

    // ==================================================================
    // GANCHO NOS EMISSORES
    // ==================================================================

    /**
     * Chamado pelos emissores logo depois do envio a SEFAZ: grava a chave desta tentativa na nfce_notas,
     * para que o agente (em qualquer computador) consiga consultar a nota se ela ficar presa.
     * Nunca lanca erro (nao pode atrapalhar a emissao).
     */
    public static void registrarChaveEnviada(int idNota, String chave, boolean autorizada) {
        if (idNota <= 0 || autorizada || chave == null || !chave.matches("\\d{44}")) return;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "UPDATE nfce_notas SET CHAVE=? WHERE ID_NOTA=? AND STATUS <> 'AUTORIZADA'")) {
            ps.setString(1, chave);
            ps.setInt(2, idNota);
            ps.executeUpdate();
        } catch (Throwable t) {
            System.err.println("[Sequencia] chave da nota " + idNota + " nao gravada: " + t.getMessage());
        }
    }

    // ==================================================================
    // VERIFICACAO
    // ==================================================================

    private static final Object EXECUTANDO = new Object();

    /**
     * Confere todas as series da controle_numeracao.
     * @param corrigir true = resolve o que e seguro (consulta SEFAZ); false = so diagnostico
     */
    public static Relatorio verificar(boolean corrigir, String usuario) throws Exception {
        synchronized (EXECUTANDO) {
            Relatorio rel = new Relatorio();
            Config cfg = Config.carregar();
            try {
                ConfigFiscal.carregar();
            } catch (Throwable t) {
                rel.aviso = "Configuracao fiscal nao carregada neste computador: so diagnostico, sem consulta a SEFAZ.";
                corrigir = false;
            }
            try (Connection c = conexao()) {
                garantirEstrutura(c);
                if (!travar(c)) {
                    rel.aviso = "Outro computador esta verificando a sequencia agora. Tente de novo em instantes.";
                    log(rel.aviso);
                    return rel;
                }
                try {
                    List<String[]> series = new ArrayList<>();
                    try (Statement st = c.createStatement();
                         ResultSet rs = st.executeQuery("SELECT MODELO, SERIE, ULTIMO_NUMERO FROM controle_numeracao ORDER BY MODELO, SERIE")) {
                        while (rs.next()) series.add(new String[]{rs.getString(1).trim(), rs.getString(2), rs.getString(3)});
                    }
                    for (String[] s : series) {
                        verificarSerie(c, s[0], Integer.parseInt(s[1]), Integer.parseInt(s[2]), cfg, corrigir, usuario, rel);
                    }
                } finally {
                    destravar(c);
                }
            }
            // copia organizada (pasta do mes) dos XMLs que ja existiam antes desta versao
            try {
                // 1.9.9: o que ficou no C: enquanto o servidor estava fora vai para o servidor
                int[] env = fiscal.XmlMensal.enviarPendentes(null);
                if (env != null && env[0] > 0) {
                    rel.acoes.add(env[0] + " XML(s) enviado(s) da pasta local para o servidor (" + fiscal.XmlMensal.baseServidor() + ")");
                    log(env[0] + " XML(s) enviado(s) da pasta local para o servidor (" + fiscal.XmlMensal.baseServidor() + ").");
                }
                int org = fiscal.XmlMensal.organizarExistentes();
                if (org > 0) {
                    rel.acoes.add(org + " XML(s) copiado(s) para " + fiscal.XmlMensal.baseEmUso());
                    log(org + " XML(s) copiado(s) para a pasta fiscal (" + fiscal.XmlMensal.baseEmUso() + ").");
                }
            } catch (Throwable ignored) { }
            // XMLs autorizados que faltam na pasta (ultimos 45 dias, ate 20 por ciclo)
            if (corrigir) {
                try {
                    long agora = System.currentTimeMillis();
                    rel.xml = gerarXmlsFaltantes(new Date(agora - 45L * 86_400_000L), new Date(agora), 20, usuario);
                    if (rel.xml.gerados > 0) rel.acoes.add(rel.xml.gerados + " XML(s) autorizado(s) gerado(s)");
                } catch (Exception e) {
                    log("Rotina de XMLs: " + msg(e));
                }
            }
            if (rel.acoes.isEmpty()) {
                log("Verificacao: " + rel.problemas.size() + " ponto(s) de atencao, nenhuma correcao automatica.");
            }
            ultimo = rel;
            for (Consumer<Relatorio> o : OUVINTES_RELATORIO) { try { o.accept(rel); } catch (Exception ignored) { } }
            return rel;
        }
    }

    private static void verificarSerie(Connection c, String modelo, int serie, int ultimoNumero, Config cfg,
                                       boolean corrigir, String usuario, Relatorio rel) throws Exception {
        Serie s = new Serie();
        s.modelo = modelo;
        s.serie = serie;
        s.ultimoNumero = ultimoNumero;
        rel.series.add(s);

        int desde = Math.max(1, ultimoNumero - cfg.janelaBuracos);
        java.util.TreeMap<Integer, Object[]> notas = new java.util.TreeMap<>();   // numero -> {status, id, chave, data, motivo}
        try (PreparedStatement ps = c.prepareStatement("SELECT NUMERO, STATUS, ID_NOTA, CHAVE, DATA_EMISSAO, MOTIVO FROM nfce_notas "
                + "WHERE MODELO=? AND SERIE=? AND NUMERO >= ? ORDER BY NUMERO")) {
            ps.setString(1, modelo);
            ps.setInt(2, serie);
            ps.setInt(3, desde);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String st = rs.getString(2) == null ? "" : rs.getString(2).trim().toUpperCase();
                    notas.put(rs.getInt(1), new Object[]{st, rs.getInt(3), nvl(rs.getString(4)).trim(), util.DataBanco.ler(rs, 5), nvl(rs.getString(6))});
                    if ("AUTORIZADA".equals(st)) s.maiorAutorizado = Math.max(s.maiorAutorizado, rs.getInt(1));
                    s.maiorUsado = Math.max(s.maiorUsado, rs.getInt(1));
                }
            }
        }

        // ---- buracos: abaixo do ULTIMO_NUMERO, a partir da primeira nota conhecida da janela
        if (!notas.isEmpty()) {
            int primeiro = notas.firstKey();
            int ate = Math.min(ultimoNumero, s.maiorUsado);
            Problema aberto = null;
            for (int n = primeiro; n <= ate; n++) {
                if (notas.containsKey(n)) { aberto = null; continue; }
                if (aberto == null) {
                    aberto = novo(Problema.BURACO, modelo, serie, n);
                    aberto.detalhe = "Numero sem nota no sistema. Reaproveite (o sistema usa nas proximas notas) "
                            + "ou inutilize na SEFAZ (prazo: ate o dia 10 do mes seguinte).";
                    rel.problemas.add(aberto);
                } else {
                    aberto.numeroFim = n;
                }
                s.buracos++;
            }
        }

        // ---- notas presas
        long limite = System.currentTimeMillis() - cfg.minutosPendente * 60_000L;
        for (java.util.Map.Entry<Integer, Object[]> e : notas.entrySet()) {
            String st = (String) e.getValue()[0];
            if (!"PENDENTE".equals(st) && !"SEM_RESPOSTA".equals(st) && !"VERIFICAR".equals(st)) continue;
            s.presas++;
            int numero = e.getKey();
            int idNota = (Integer) e.getValue()[1];
            String chaveBanco = (String) e.getValue()[2];
            Timestamp data = (Timestamp) e.getValue()[3];
            String motivo = (String) e.getValue()[4];

            Problema p = novo(Problema.AGUARDANDO, modelo, serie, numero);
            p.idNota = idNota;
            p.status = st;
            List<File> arquivos = arquivosDaNota(modelo, numero);
            long ultimaAtividade = Math.max(data == null ? 0 : data.getTime(), ultimaModificacao(arquivos));
            Set<String> chaves = new LinkedHashSet<>();
            if (chaveBanco.matches("\\d{44}") && confere(chaveBanco, modelo, serie, numero)) chaves.add(chaveBanco);
            for (File f : arquivos) {
                String ch = chaveDoArquivo(f);
                if (ch != null && confere(ch, modelo, serie, numero)) chaves.add(ch);
            }
            if (!chaves.isEmpty()) p.chave = chaves.iterator().next();

            // ja resolvida antes pelo agente (autorizada sem venda): so continua avisando
            if ("VERIFICAR".equals(st) && motivo.startsWith("AGENTE: AUTORIZADA")) {
                p.tipo = Problema.AUTORIZADA_SEM_VENDA;
                p.chave = chaveBanco;
                p.detalhe = motivo.substring(7);
                rel.problemas.add(p);
                continue;
            }
            if (ultimaAtividade > limite) {
                p.detalhe = "Parada ha menos de " + cfg.minutosPendente + " min: a tela pode estar tentando de novo. O agente espera.";
                rel.problemas.add(p);
                continue;
            }
            if (chaves.isEmpty()) {
                p.tipo = Problema.CONFERIR;
                p.detalhe = "Nenhuma chave encontrada (nota antiga ou emitida em outro computador antes desta versao). "
                        + "Confira no portal da NF-e e use Liberar (reaproveitar) ou Inutilizar.";
                rel.problemas.add(p);
                continue;
            }
            if (!corrigir) {
                p.tipo = Problema.CONFERIR;
                p.detalhe = "Chave " + p.chave + ". Clique em Verificar e corrigir para consultar a SEFAZ.";
                rel.problemas.add(p);
                continue;
            }

            // ---- consulta a SEFAZ todas as chaves (tentativas) desta nota
            try {
            SefazNfeClient sefaz = new SefazNfeClient();
            RetornoNfce autorizada = null, cancelada = null, denegada = null;
            boolean semResposta = false, todasNaoConstam = true;
            StringBuilder consultas = new StringBuilder();
            for (String ch : chaves) {
                RetornoNfce r = sefaz.consultarProtocolo(ch);
                consultas.append(consultas.length() == 0 ? "" : " | ").append(ch.substring(34)).append(": ")
                        .append(r.semResposta ? "sem resposta" : r.cStat + " " + r.motivo);
                if (r.semResposta) { semResposta = true; todasNaoConstam = false; continue; }
                if (r.autorizada) { autorizada = r; todasNaoConstam = false; }
                else if ("101".equals(r.cStat) || "151".equals(r.cStat) || "155".equals(r.cStat)) { cancelada = r; todasNaoConstam = false; }
                else if (r.isDenegada()) { denegada = r; todasNaoConstam = false; }
                else if (!"217".equals(r.cStat)) todasNaoConstam = false;
            }

            if (autorizada != null) {
                String det = "AUTORIZADA chave " + autorizada.chave + " protocolo " + autorizada.protocolo
                        + " - a venda NAO foi gravada no sistema: confira o pedido e emita/vincule, ou cancele a NF-e na SEFAZ.";
                atualizarNota(c, idNota, "VERIFICAR", "AGENTE: " + det, autorizada.chave, autorizada.protocolo);
                salvarXmlAutorizado(modelo, autorizada, arquivos);
                registrar(c, modelo, serie, numero, st, "VERIFICAR", "AUTORIZADA_SEM_VENDA", det, usuario);
                rel.acoes.add(p.documento() + " " + numero + ": AUTORIZADA na SEFAZ (sem venda) - ALERTA");
                log("ALERTA " + p.documento() + " " + numero + "/" + serie + ": " + det);
                p.tipo = Problema.AUTORIZADA_SEM_VENDA;
                p.chave = autorizada.chave;
                p.detalhe = det;
                rel.problemas.add(p);
            } else if (cancelada != null) {
                atualizarNota(c, idNota, "CANCELADA", "AGENTE: cancelada na SEFAZ (" + cancelada.cStat + " " + cancelada.motivo + ")",
                        cancelada.chave, cancelada.protocolo);
                sincronizarFaturamento(c, idNota, "CANCELADA", "AGENTE: cancelada na SEFAZ");
                registrar(c, modelo, serie, numero, st, "CANCELADA", "CONSULTA_SEFAZ", cancelada.cStat + " " + cancelada.motivo, usuario);
                rel.acoes.add(p.documento() + " " + numero + ": cancelada na SEFAZ - situacao corrigida");
                log(p.documento() + " " + numero + "/" + serie + ": estava " + st + ", e CANCELADA na SEFAZ. Corrigido.");
            } else if (denegada != null) {
                atualizarNota(c, idNota, "DENEGADA", "AGENTE: denegada (" + denegada.cStat + " " + denegada.motivo + ")",
                        denegada.chave, denegada.protocolo);
                sincronizarFaturamento(c, idNota, "DENEGADA", "AGENTE: denegada na SEFAZ");
                registrar(c, modelo, serie, numero, st, "DENEGADA", "CONSULTA_SEFAZ", denegada.cStat + " " + denegada.motivo, usuario);
                rel.acoes.add(p.documento() + " " + numero + ": denegada - situacao corrigida");
                log(p.documento() + " " + numero + "/" + serie + ": DENEGADA na SEFAZ. Corrigido.");
            } else if (todasNaoConstam) {
                String det = "nao consta na SEFAZ (217) em " + chaves.size() + " tentativa(s): numero liberado para a proxima nota";
                atualizarNota(c, idNota, "REJEITADA", "AGENTE: " + det, null, null);
                sincronizarFaturamento(c, idNota, "REJEITADA", "AGENTE: nao consta na SEFAZ - pedidos liberados");
                registrar(c, modelo, serie, numero, st, "REJEITADA", "LIBERADO_217", det, usuario);
                rel.acoes.add(p.documento() + " " + numero + ": nao chegou na SEFAZ - numero sera reaproveitado");
                log(p.documento() + " " + numero + "/" + serie + ": estava " + st + ", " + det + ".");
            } else if (semResposta) {
                p.tipo = Problema.SEM_RESPOSTA;
                p.detalhe = "A SEFAZ nao respondeu a consulta. O agente tenta de novo no proximo ciclo. " + consultas;
                rel.problemas.add(p);
            } else {
                p.tipo = Problema.CONFERIR;
                p.detalhe = "Retorno da SEFAZ nao reconhecido: " + consultas + ". Confira no portal da NF-e.";
                rel.problemas.add(p);
            }
            } catch (Exception ex) {
                log(p.documento() + " " + numero + "/" + serie + ": nao resolvida - " + msg(ex));
                p.tipo = Problema.CONFERIR;
                p.detalhe = "Erro ao resolver: " + msg(ex);
                rel.problemas.add(p);
            }
        }
    }

    // ==================================================================
    // ACOES MANUAIS (tela do agente)
    // ==================================================================

    /** Buraco: grava os numeros como REJEITADA para o sistema usar nas proximas notas. */
    public static String reaproveitarBuraco(String modelo, int serie, int ini, int fim, String usuario) throws Exception {
        if (fim - ini > 999) throw new IllegalArgumentException("Reaproveite no maximo 1000 numeros por vez.");
        int n = 0;
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO nfce_notas (MODELO, SERIE, NUMERO, STATUS, MOTIVO) "
                    + "VALUES (?, ?, ?, 'REJEITADA', ?)")) {
                for (int i = ini; i <= fim; i++) {
                    ps.setString(1, modelo);
                    ps.setInt(2, serie);
                    ps.setInt(3, i);
                    ps.setString(4, "AGENTE: buraco na sequencia, reaproveitar (" + usuario + ")");
                    n += ps.executeUpdate();
                }
            }
            registrar(c, modelo, serie, ini, "", "REJEITADA", "REAPROVEITAR_BURACO", "numeros " + ini + (fim > ini ? " a " + fim : ""), usuario);
        }
        String m = n + " numero(s) liberado(s): " + ini + (fim > ini ? " a " + fim : "") + ". O sistema usa nas proximas notas "
                + "(se a SEFAZ disser que ja existe, o numero e descartado sozinho e segue o proximo).";
        log(m + " (" + usuario + ")");
        return m;
    }

    /** Nota presa que o usuario conferiu no portal da NF-e e NAO esta autorizada: volta para REJEITADA. */
    public static String liberar(int idNota, String usuario) throws Exception {
        try (Connection c = conexao()) {
            String st, modelo;
            int serie, numero;
            try (PreparedStatement ps = c.prepareStatement("SELECT STATUS, MODELO, SERIE, NUMERO FROM nfce_notas WHERE ID_NOTA=?")) {
                ps.setInt(1, idNota);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Nota nao encontrada.");
                    st = nvl(rs.getString(1)).trim();
                    modelo = rs.getString(2).trim();
                    serie = rs.getInt(3);
                    numero = rs.getInt(4);
                }
            }
            if (!"PENDENTE".equals(st) && !"SEM_RESPOSTA".equals(st) && !"VERIFICAR".equals(st)) {
                throw new IllegalArgumentException("A nota esta " + st + ": so da para liberar PENDENTE / SEM_RESPOSTA / VERIFICAR.");
            }
            atualizarNota(c, idNota, "REJEITADA", "LIBERADA PELO ADMIN (" + usuario + "): conferido que nao foi autorizada", null, null);
            sincronizarFaturamento(c, idNota, "REJEITADA", "LIBERADA PELO ADMIN (" + usuario + ")");
            registrar(c, modelo, serie, numero, st, "REJEITADA", "LIBERADO_MANUAL", "conferido no portal", usuario);
            String m = ("55".equals(modelo) ? "NF-e " : "NFC-e ") + numero + " liberada: o numero sera usado na proxima nota.";
            log(m + " (" + usuario + ")");
            return m;
        }
    }

    /** Inutiliza a faixa na SEFAZ e registra (Relatorio Fiscal + nfce_notas INUTILIZADA). */
    public static String inutilizar(String modelo, int serie, int ini, int fim, String justificativa, String usuario) throws Exception {
        if (justificativa == null || justificativa.trim().length() < 15) {
            throw new IllegalArgumentException("A justificativa precisa ter pelo menos 15 caracteres.");
        }
        ConfigFiscal.carregar();
        try (Connection c = conexao()) {
            // nao inutiliza numero com nota em andamento/autorizada no sistema
            try (PreparedStatement ps = c.prepareStatement("SELECT NUMERO, STATUS FROM nfce_notas WHERE MODELO=? AND SERIE=? "
                    + "AND NUMERO BETWEEN ? AND ? AND STATUS NOT IN ('REJEITADA','PENDENTE','SEM_RESPOSTA','VERIFICAR') LIMIT 1")) {
                ps.setString(1, modelo);
                ps.setInt(2, serie);
                ps.setInt(3, ini);
                ps.setInt(4, fim);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) throw new IllegalArgumentException("O numero " + rs.getInt(1) + " esta " + rs.getString(2)
                            + " no sistema: nao pode ser inutilizado.");
                }
            }
        }
        SefazNfeClient.ResultadoEvento r = new SefazNfeClient().inutilizar(modelo, serie, ini, fim, justificativa.trim());
        if (!r.sucesso) {
            String m = "SEFAZ recusou a inutilizacao: " + r.cStat + " - " + r.motivo
                    + ("241".equals(r.cStat) || "256".equals(r.cStat) ? " (algum numero da faixa ja foi usado: confira no portal)" : "");
            log(m);
            throw new Exception(m);
        }
        try {
            Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
            Files.createDirectories(pasta);
            Files.write(pasta.resolve("INUT_" + modelo + "_" + serie + "_" + ini + "_" + fim + ".xml"), r.xml.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log("Inutilizacao feita, mas o XML nao foi salvo: " + e.getMessage());
        }
        String reg = new relatoriofiscal.InutilizacaoRepository().registrar(modelo, serie, ini, fim, null, r.protocolo,
                justificativa.trim(), "SEFAZ", usuario);
        try (Connection c = conexao()) {
            // as notas presas da faixa tambem ficam INUTILIZADA
            try (PreparedStatement ps = c.prepareStatement("UPDATE nfce_notas SET STATUS='INUTILIZADA', MOTIVO=? WHERE MODELO=? AND SERIE=? "
                    + "AND NUMERO BETWEEN ? AND ? AND STATUS IN ('REJEITADA','PENDENTE','SEM_RESPOSTA','VERIFICAR')")) {
                ps.setString(1, "INUTILIZADA protocolo " + r.protocolo);
                ps.setString(2, modelo);
                ps.setInt(3, serie);
                ps.setInt(4, ini);
                ps.setInt(5, fim);
                ps.executeUpdate();
            }
            registrar(c, modelo, serie, ini, "", "INUTILIZADA", "INUTILIZACAO",
                    "numeros " + ini + (fim > ini ? " a " + fim : "") + " protocolo " + r.protocolo, usuario);
        }
        String m = "Inutilizados na SEFAZ: " + ini + (fim > ini ? " a " + fim : "") + " (protocolo " + r.protocolo + "). " + reg;
        log(m);
        return m;
    }

    // ==================================================================
    // XMLs AUTORIZADOS QUE FALTAM NA PASTA
    // ==================================================================

    public static final class ResultadoXml {
        /** Notas autorizadas/canceladas conferidas no periodo. */
        public int conferidas;
        /** Sem o XML autorizado na pasta xml. */
        public int faltando;
        public int gerados;
        public int pdfs;
        /** Sem o XML enviado neste computador (emitida em outro computador ou arquivo apagado). */
        public int semEnviado;
        /** SEFAZ nao respondeu / nao devolveu o protocolo: tenta de novo depois. */
        public int semProtocolo;
        /** Parou no limite desta execucao (rodar de novo continua). */
        public int restantes;
        public final List<String> linhas = new ArrayList<>();

        public String resumo() {
            if (faltando == 0) return conferidas + " nota(s) conferida(s): todos os XMLs estao na pasta.";
            return conferidas + " conferida(s), " + faltando + " sem XML: " + gerados + " gerado(s)"
                    + (pdfs > 0 ? " (+" + pdfs + " DANFE)" : "")
                    + (semEnviado > 0 ? ", " + semEnviado + " sem o XML enviado neste computador" : "")
                    + (semProtocolo > 0 ? ", " + semProtocolo + " sem resposta da SEFAZ (tentar depois)" : "")
                    + (restantes > 0 ? ", " + restantes + " para a proxima rodada" : "") + ".";
        }
    }

    private static final Pattern CSTAT_PROT = Pattern.compile("<infProt[^>]*>.*?<cStat>(\\d+)</cStat>", Pattern.DOTALL);

    /**
     * Gera SO os XMLs autorizados (nfeProc) que nao estao em PASTA_NFCE/CNPJ/xml:
     * pega a NF-e enviada (XML de cada tentativa guardado na pasta) + protocolo consultado na SEFAZ pela chave.
     * Notas que ja tem XML nao sao tocadas. Tambem gera a DANFE se ela faltar.
     * @param limite maximo de consultas a SEFAZ nesta execucao
     */
    public static ResultadoXml gerarXmlsFaltantes(Date de, Date ate, int limite, String usuario) throws Exception {
        ConfigFiscal.carregar();
        ResultadoXml res = new ResultadoXml();
        Path pastaXml = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
        List<Object[]> notas = new ArrayList<>();   // modelo, serie, numero, chave, status
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT MODELO, SERIE, NUMERO, CHAVE, STATUS FROM nfce_notas WHERE STATUS IN ('AUTORIZADA','CANCELADA') "
                        + "AND CHAVE IS NOT NULL AND LENGTH(TRIM(CHAVE)) = 44 AND DATA_EMISSAO BETWEEN ? AND ? "
                        + "ORDER BY DATA_EMISSAO DESC")) {
            util.DataBanco.definir(ps, 1, new Timestamp(inicioDoDia(de)));
            util.DataBanco.definir(ps, 2, new Timestamp(inicioDoDia(ate) + 86_400_000L - 1));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    notas.add(new Object[]{rs.getString(1).trim(), rs.getInt(2), rs.getInt(3), rs.getString(4).trim(), rs.getString(5).trim()});
                }
            }
        }
        SefazNfeClient sefaz = null;
        int consultas = 0;
        for (Object[] n : notas) {
            String modelo = (String) n[0];
            int serie = (Integer) n[1], numero = (Integer) n[2];
            String chave = (String) n[3], status = (String) n[4];
            String doc = ("65".equals(modelo) ? "NFC-e " : "NF-e ") + numero + "/" + serie;
            res.conferidas++;
            Path destino = pastaXml.resolve(chave + ("65".equals(modelo) ? "-nfce.xml" : "-nfe.xml"));
            if (Files.exists(destino)) continue;
            res.faltando++;

            // NF-e enviada (assinada) desta chave, guardada em alguma tentativa
            String nfeAssinada = null;
            for (File f : arquivosDaNota(modelo, numero)) {
                if (chave.equals(chaveDoArquivo(f))) {
                    nfeAssinada = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)
                            .replaceFirst("^\\s*<\\?xml[^>]*>", "").trim();
                    break;
                }
            }
            if (nfeAssinada == null || !nfeAssinada.startsWith("<NFe")) {
                res.semEnviado++;
                res.linhas.add(doc + ": XML enviado nao esta neste computador (rode a rotina no computador que emitiu).");
                continue;
            }
            if (consultas >= limite) { res.restantes++; continue; }

            if (sefaz == null) sefaz = new SefazNfeClient();
            consultas++;
            RetornoNfce r = sefaz.consultarProtocolo(chave);
            String prot = r.respostaBruta == null ? "" : r.respostaBruta.trim().replaceFirst("^\\s*<\\?xml[^>]*>", "");
            Matcher m = CSTAT_PROT.matcher(prot);
            boolean protOk = prot.contains("protNFe") && prot.contains(chave) && m.find()
                    && ("100".equals(m.group(1)) || "150".equals(m.group(1)));
            if (r.semResposta || !protOk) {
                res.semProtocolo++;
                res.linhas.add(doc + ": protocolo nao obtido (" + (r.semResposta ? r.motivo : r.cStat + " " + r.motivo) + ").");
                continue;
            }
            String proc = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc xmlns=\"" + fiscal.sefaz.NfeXml.NS + "\" versao=\""
                    + fiscal.sefaz.NfeXml.VERSAO + "\">" + nfeAssinada + prot + "</nfeProc>";
            Files.createDirectories(pastaXml);
            Files.write(destino, proc.getBytes(StandardCharsets.UTF_8));
            fiscal.XmlMensal.copiar(destino.toFile());
            res.gerados++;
            String linha = doc + ": XML gerado (" + destino.getFileName() + ")" + ("CANCELADA".equals(status) ? " - nota CANCELADA" : "");

            // DANFE, se tambem faltar
            try {
                Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE);
                boolean temPdf = Files.exists(pasta.resolve(("65".equals(modelo) ? "DANFE_NFCE_" : "DANFE_NFE_") + chave + ".pdf"));
                if (!temPdf && !"CANCELADA".equals(status)) {
                    File pdf = "65".equals(modelo) ? fiscal.EmissorNfceService.baixarDanfe(chave) : fiscal.EmissorNfeService.pdfDaChave(chave);
                    if (pdf != null && pdf.isFile()) { res.pdfs++; linha += " + DANFE"; }
                }
            } catch (Throwable t) {
                linha += " (DANFE nao gerada: " + msg(t) + ")";
            }
            res.linhas.add(linha);
            try (Connection c = conexao()) {
                garantirEstrutura(c);
                registrar(c, modelo, serie, numero, status, status, "GERAR_XML", "XML autorizado gerado: " + destino.getFileName(), usuario);
            } catch (Exception ignored) { }
        }
        log("XMLs: " + res.resumo());
        for (String l : res.linhas) log("  " + l);
        return res;
    }

    private static long inicioDoDia(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Ultimas acoes registradas no banco (de todos os computadores). */
    public static List<String> historicoBanco(int limite) {
        List<String> l = new ArrayList<>();
        try (Connection c = conexao()) {
            garantirEstrutura(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT DATA, MODELO, SERIE, NUMERO, SITUACAO_ANTES, SITUACAO_DEPOIS, ACAO, "
                    + "DETALHE, USUARIO, COMPUTADOR FROM agente_sequencia_log ORDER BY ID DESC LIMIT ?")) {
                ps.setInt(1, limite);
                try (ResultSet rs = ps.executeQuery()) {
                    SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm");
                    while (rs.next()) {
                        l.add(f.format(util.DataBanco.ler(rs, 1)) + "  " + ("55".equals(rs.getString(2)) ? "NF-e " : "NFC-e ") + rs.getInt(4)
                                + "/" + rs.getInt(3) + "  " + nvl(rs.getString(5)) + " -> " + nvl(rs.getString(6)) + "  [" + rs.getString(7) + "] "
                                + nvl(rs.getString(8)) + "  (" + nvl(rs.getString(9)) + " @ " + nvl(rs.getString(10)) + ")");
                    }
                }
            }
        } catch (Exception e) {
            l.add("Historico indisponivel: " + e.getMessage());
        }
        return l;
    }

    // ==================================================================
    // AUXILIARES
    // ==================================================================

    private static Connection conexao() throws SQLException {
        Connection c = util.Conexao.getConexao();
        if (c == null) throw new SQLException("Sem conexao com o banco.");
        return c;
    }

    private static volatile boolean estruturaOk;

    private static void garantirEstrutura(Connection c) throws SQLException {
        if (estruturaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS agente_sequencia_log ("
                    + " ID INT AUTO_INCREMENT PRIMARY KEY, DATA DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " MODELO CHAR(2) NOT NULL, SERIE INT NOT NULL, NUMERO INT NOT NULL,"
                    + " SITUACAO_ANTES VARCHAR(20), SITUACAO_DEPOIS VARCHAR(20), ACAO VARCHAR(30) NOT NULL,"
                    + " DETALHE VARCHAR(500), USUARIO VARCHAR(60), COMPUTADOR VARCHAR(60),"
                    + " INDEX idx_agseq_num (MODELO, SERIE, NUMERO))");
        }
        estruturaOk = true;
    }

    private static boolean travar(Connection c) {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT GET_LOCK('" + TRAVA + "', 0)")) {
            return rs.next() && rs.getInt(1) == 1;
        } catch (Exception e) {
            return true;   // banco sem GET_LOCK: segue (pior caso, dois computadores verificam juntos)
        }
    }

    private static void destravar(Connection c) {
        try (Statement st = c.createStatement()) { st.execute("SELECT RELEASE_LOCK('" + TRAVA + "')"); } catch (Exception ignored) { }
    }

    private static void atualizarNota(Connection c, int idNota, String status, String motivo, String chave, String protocolo)
            throws SQLException {
        String sql = "UPDATE nfce_notas SET STATUS=?, MOTIVO=?" + (chave != null ? ", CHAVE=?" : "") + (protocolo != null ? ", PROTOCOLO=?" : "")
                + " WHERE ID_NOTA=? AND STATUS IN ('PENDENTE','SEM_RESPOSTA','VERIFICAR')";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, status);
            ps.setString(i++, corta(motivo, 500));
            if (chave != null) ps.setString(i++, chave);
            if (protocolo != null) ps.setString(i++, corta(protocolo, 20));
            ps.setInt(i, idNota);
            if (ps.executeUpdate() == 0) throw new SQLException("A nota " + idNota + " mudou de situacao durante a verificacao (outra tela?).");
        }
    }

    /** Mantem o modulo Faturamento coerente (fat_nota aponta para a nfce_notas). */
    private static void sincronizarFaturamento(Connection c, int idNota, String status, String motivo) {
        try (PreparedStatement ps = c.prepareStatement("UPDATE fat_nota SET STATUS=?, MOTIVO=? WHERE ID_NOTA_CONTROLE=? "
                + "AND STATUS IN ('PENDENTE','SEM_RESPOSTA','VERIFICAR')")) {
            ps.setString(1, status);
            ps.setString(2, corta(motivo, 500));
            ps.setInt(3, idNota);
            ps.executeUpdate();
        } catch (SQLException e) {
            // tabela do Faturamento pode nao existir: ignora
        }
    }

    private static void registrar(Connection c, String modelo, int serie, int numero, String antes, String depois, String acao,
                                  String detalhe, String usuario) {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO agente_sequencia_log (MODELO, SERIE, NUMERO, SITUACAO_ANTES, "
                + "SITUACAO_DEPOIS, ACAO, DETALHE, USUARIO, COMPUTADOR) VALUES (?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, modelo);
            ps.setInt(2, serie);
            ps.setInt(3, numero);
            ps.setString(4, corta(antes, 20));
            ps.setString(5, corta(depois, 20));
            ps.setString(6, corta(acao, 30));
            ps.setString(7, corta(detalhe, 500));
            ps.setString(8, corta(usuario, 60));
            ps.setString(9, corta(computador(), 60));
            ps.executeUpdate();
        } catch (SQLException e) {
            log("Log do agente nao gravado: " + e.getMessage());
        }
    }

    /** XMLs enviados desta nota guardados neste computador (todas as tentativas). */
    static List<File> arquivosDaNota(String modelo, int numero) {
        List<File> l = new ArrayList<>();
        try {
            File pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE).toFile();
            String[] prefixos = "65".equals(modelo) ? new String[]{"NFCE_" + numero + "_T"}
                    : new String[]{"NFE_" + numero + "_T", "FAT_NFE_" + numero + "_T"};
            File[] fs = pasta.listFiles();
            if (fs == null) return l;
            for (File f : fs) {
                String n = f.getName();
                for (String pre : prefixos) {
                    if (n.startsWith(pre) && (n.endsWith("_enviado.xml") || n.endsWith("_retorno.log"))) l.add(f);
                }
            }
        } catch (Exception ignored) { }
        return l;
    }

    private static long ultimaModificacao(List<File> fs) {
        long m = 0;
        for (File f : fs) m = Math.max(m, f.lastModified());
        return m;
    }

    private static final Pattern ID_CHAVE = Pattern.compile("Id=\"NFe(\\d{44})\"");

    static String chaveDoArquivo(File f) {
        if (!f.getName().endsWith("_enviado.xml")) return null;
        try {
            String x = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = ID_CHAVE.matcher(x);
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** A chave e mesmo deste modelo / serie / numero (os arquivos nao tem a serie no nome). */
    static boolean confere(String chave, String modelo, int serie, int numero) {
        try {
            return chave.substring(20, 22).equals(modelo)
                    && Integer.parseInt(chave.substring(22, 25)) == serie
                    && Integer.parseInt(chave.substring(25, 34)) == numero;
        } catch (Exception e) {
            return false;
        }
    }

    /** Nota autorizada encontrada pela consulta: salva o XML autorizado (nfeProc) se tiver a NFe enviada. */
    private static void salvarXmlAutorizado(String modelo, RetornoNfce r, List<File> arquivos) {
        try {
            String nfeAssinada = null;
            for (File f : arquivos) {
                if (r.chave.equals(chaveDoArquivo(f))) {
                    nfeAssinada = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replaceFirst("^<\\?xml[^>]*>", "");
                    break;
                }
            }
            if (nfeAssinada == null || r.respostaBruta == null || !r.respostaBruta.contains("protNFe")) return;
            String proc = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc xmlns=\"" + fiscal.sefaz.NfeXml.NS + "\" versao=\""
                    + fiscal.sefaz.NfeXml.VERSAO + "\">" + nfeAssinada + r.respostaBruta + "</nfeProc>";
            Path pasta = Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
            Files.createDirectories(pasta);
            Path destino = pasta.resolve(r.chave + ("65".equals(modelo) ? "-nfce.xml" : "-nfe.xml"));
            if (!Files.exists(destino)) Files.write(destino, proc.getBytes(StandardCharsets.UTF_8));
            fiscal.XmlMensal.copiar(destino.toFile());
            log("XML autorizado salvo em " + destino);
        } catch (Exception e) {
            log("XML autorizado nao salvo: " + e.getMessage());
        }
    }

    private static Problema novo(String tipo, String modelo, int serie, int numero) {
        Problema p = new Problema();
        p.tipo = tipo;
        p.modelo = modelo;
        p.serie = serie;
        p.numeroIni = numero;
        p.numeroFim = numero;
        return p;
    }

    private static String computador() {
        try { return InetAddress.getLocalHost().getHostName(); } catch (Exception e) { return "?"; }
    }

    private static String nvl(String s) { return s == null ? "" : s; }

    private static String corta(String s, int max) { return s == null ? null : s.length() > max ? s.substring(0, max) : s; }

    static String msg(Throwable t) { return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(); }
}
