package agente;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.printing.PDFPageable;

import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.attribute.Attribute;
import javax.print.attribute.standard.PrinterIsAcceptingJobs;
import javax.print.attribute.standard.PrinterState;
import javax.print.attribute.standard.PrinterStateReason;
import javax.print.attribute.standard.PrinterStateReasons;
import javax.print.attribute.standard.Severity;
import java.awt.print.PrinterJob;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Imprimir na loja" pelo celular: o DANFE da NF-e vai para a IMPRESSORA PADRAO do Windows deste computador,
 * com o numero de vias pedido, sem janela nem pergunta. Fila de 1 thread (uma impressao por vez).
 * A situacao fica em memoria por venda e o app consulta em GET /api/vendas/{id} (campo "impressao").
 *
 * Limite do Windows: algumas impressoras (USB principalmente) aceitam o trabalho mesmo desligadas e imprimem
 * quando ligar; nesses casos a situacao fica "enviado". Fora de linha/pausada/erro informados pelo Windows
 * aparecem como ERRO no app.
 */
public final class ImpressaoLoja {

    public static final int MAX_VIAS = 5;
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final Map<Integer, Map<String, Object>> SITUACAO = new ConcurrentHashMap<>();
    private static final ExecutorService FILA = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "agente-imprimir-loja");
        t.setDaemon(true);
        return t;
    });

    private ImpressaoLoja() { }

    /** Situacao da ultima impressao pedida para a venda (null = nunca pedida desde que o sistema abriu). */
    public static Map<String, Object> situacao(int idVenda) {
        return SITUACAO.get(idVenda);
    }

    /** Pedido do celular: confere a nota e a impressora e coloca na fila. Erro de cara = IllegalArgumentException. */
    public static Map<String, Object> pedir(int idVenda, int vias, String usuario) throws Exception {
        return pedir(idVenda, vias, usuario, false);
    }

    /** 1.23.0: @param ordem imprime tambem a Ordem de Entrega (Pedido A4) do pedido, logo depois de cada via do DANFE. */
    public static Map<String, Object> pedir(int idVenda, int vias, String usuario, boolean ordem) throws Exception {
        return pedir(idVenda, vias, usuario, ordem, true);
    }

    /** 1.31.1: @param comNota false = so a Ordem de Entrega (reimpressao depois da nota emitida). */
    public static Map<String, Object> pedir(int idVenda, int vias, String usuario, boolean ordem, boolean comNota) throws Exception {
        if (vias < 1 || vias > MAX_VIAS) throw new IllegalArgumentException("Numero de vias deve ser de 1 a " + MAX_VIAS + ".");
        if (!comNota) ordem = true;
        File pdf = comNota ? VendaAgente.danfe(idVenda) : null;
        if (comNota && (pdf == null || !pdf.isFile())) throw new IllegalArgumentException("A NF-e desta venda ainda nao foi autorizada (DANFE nao disponivel).");
        File ordemPdf = null;
        if (ordem) {
            try {
                ordemPdf = VendaAgente.ordemEntrega(idVenda);
            } catch (Exception e) {
                throw new IllegalArgumentException("Ordem de Entrega nao gerada: " + ClienteAgente.msg(e));
            }
            if (ordemPdf == null || !ordemPdf.isFile())
                throw new IllegalArgumentException("Esta venda ainda nao tem pedido no sistema: a Ordem de Entrega nao pode ser impressa.");
        }
        final File ordemFinal = ordemPdf;
        Map<String, Object> atual = SITUACAO.get(idVenda);
        if (atual != null && ("NA_FILA".equals(atual.get("status")) || "IMPRIMINDO".equals(atual.get("status"))))
            throw new IllegalArgumentException("Esta nota ja esta sendo impressa. Aguarde.");
        PrintService ps = impressoraPadrao();
        String problema = problema(ps);
        if (problema != null) {
            gravar(idVenda, "ERRO", problema, vias, ps == null ? "" : ps.getName());
            AgenteVendas.log("Venda #" + idVenda + ": impressao na loja NAO feita - " + problema);
            throw new IllegalArgumentException(problema);
        }
        gravar(idVenda, "NA_FILA", "Na fila da impressora " + ps.getName() + "...", vias, ps.getName());
        AgenteVendas.log("Venda #" + idVenda + ": imprimir na loja " + vias + " via(s) em " + ps.getName()
                + (pdf == null ? " so da Ordem de Entrega" : ordemFinal != null ? " com a Ordem de Entrega" : "") + " (" + usuario + ")");
        FILA.submit(() -> imprimir(idVenda, pdf, ordemFinal, vias));
        return mapa("ok", true, "mensagem", "Enviado para a impressora da loja (" + vias + " via" + (vias > 1 ? "s" : "")
                        + (pdf == null ? " da Ordem de Entrega" : ordemFinal != null ? " da nota e da Ordem de Entrega" : "") + ").",
                "impressao", SITUACAO.get(idVenda));
    }

    /**
     * 1.21.0: DANFE de outra loja da empresa, mandado pelo Painel de Gestão para sair na impressora DESTE computador
     * (ex.: nota emitida na filial, impressa na matriz). Confere o PDF e a impressora e põe na fila.
     */
    public static Map<String, Object> imprimirRecebido(byte[] pdf, int vias, String nome, String origem) throws Exception {
        if (vias < 1 || vias > MAX_VIAS) throw new IllegalArgumentException("Numero de vias deve ser de 1 a " + MAX_VIAS + ".");
        if (pdf == null || pdf.length < 5 || pdf[0] != '%' || pdf[1] != 'P' || pdf[2] != 'D' || pdf[3] != 'F')
            throw new IllegalArgumentException("O documento recebido nao e um PDF.");
        PrintService ps = impressoraPadrao();
        String problema = problema(ps);
        if (problema != null) throw new IllegalArgumentException("Impressora desta loja: " + problema);
        String n = nome == null ? "" : nome.replaceAll("[^A-Za-z0-9_.-]", "");
        if (n.isEmpty()) n = "DANFE";
        File tmp = File.createTempFile("painel-" + n.replaceAll("(?i)\\.pdf$", "") + "-", ".pdf");
        tmp.deleteOnExit();
        java.nio.file.Files.write(tmp.toPath(), pdf);
        final String impressora = ps.getName();
        final String rotulo = n;
        AgenteVendas.log("Painel: imprimir " + vias + " via(s) de " + rotulo + " (de " + (origem == null ? "?" : origem) + ") em " + impressora);
        FILA.submit(() -> {
            try (PDDocument doc = PDDocument.load(tmp)) {
                for (int i = 1; i <= vias; i++) {
                    PrinterJob job = PrinterJob.getPrinterJob();
                    job.setPrintService(ps);
                    job.setJobName(rotulo.replaceAll("(?i)\\.pdf$", "") + (vias > 1 ? " via " + i + "/" + vias : ""));
                    job.setPageable(new PDFPageable(doc));
                    job.print();
                }
                AgenteVendas.log("Painel: " + rotulo + " impresso em " + impressora);
            } catch (Throwable t) {
                AgenteVendas.log("Painel: erro ao imprimir " + rotulo + " - " + ClienteAgente.msg(t));
            } finally {
                if (!tmp.delete()) tmp.deleteOnExit();
            }
        });
        return mapa("ok", true, "mensagem", "Enviado para a impressora " + impressora + " (" + vias + " via" + (vias > 1 ? "s" : "") + ").");
    }

    private static void imprimir(int idVenda, File pdf, File ordemPdf, int vias) {
        PrintService ps = impressoraPadrao();
        String nome = ps == null ? "" : ps.getName();
        try {
            String problema = problema(ps);
            if (problema != null) throw new IllegalStateException(problema);
            gravar(idVenda, "IMPRIMINDO", "Imprimindo em " + nome + "...", vias, nome);
            try (PDDocument doc = pdf == null ? null : PDDocument.load(pdf);
                 PDDocument ordem = ordemPdf == null ? null : PDDocument.load(ordemPdf)) {
                // uma tarefa por via: alguns drivers ignoram o "numero de copias" do Java
                // 1.23.0: com a Ordem de Entrega, cada via sai nota + ordem (igual ao desktop)
                // 1.31.1: sem o DANFE (pdf null) sai so a Ordem de Entrega
                for (int i = 1; i <= vias; i++) {
                    if (doc != null) {
                        PrinterJob job = PrinterJob.getPrinterJob();
                        job.setPrintService(ps);
                        job.setJobName("DANFE " + pdf.getName().replaceAll("(?i)\\.pdf$", "") + (vias > 1 ? " via " + i + "/" + vias : ""));
                        job.setPageable(new PDFPageable(doc));
                        job.print();
                    }
                    if (ordem != null) {
                        PrinterJob jo = PrinterJob.getPrinterJob();
                        jo.setPrintService(ps);
                        jo.setJobName("ORDEM DE ENTREGA " + ordemPdf.getName().replaceAll("(?i)\\.pdf$", "") + (vias > 1 ? " via " + i + "/" + vias : ""));
                        jo.setPageable(new PDFPageable(ordem));
                        jo.print();
                    }
                }
            }
            // o Windows pode marcar a impressora como fora de linha logo depois de receber o trabalho
            Thread.sleep(3000);
            problema = problema(ps);
            if (problema != null) {
                gravar(idVenda, "ERRO", problema + " O documento ficou na fila do Windows e sai quando a impressora voltar.", vias, nome);
                AgenteVendas.log("Venda #" + idVenda + ": impressao enviada, mas " + problema);
                return;
            }
            gravar(idVenda, "IMPRESSO", "Enviado para " + nome + ": " + vias + " via" + (vias > 1 ? "s" : "")
                    + (pdf == null ? " da Ordem de Entrega" : ordemPdf != null ? " da nota e da Ordem de Entrega" : "") + ".", vias, nome);
            AgenteVendas.log("Venda #" + idVenda + ": " + (pdf == null ? "Ordem de Entrega" : "DANFE") + " impresso na loja (" + vias + " via(s), " + nome + ")");
        } catch (Throwable t) {
            String m = "Erro ao imprimir" + (nome.isEmpty() ? "" : " em " + nome) + ": " + ClienteAgente.msg(t);
            gravar(idVenda, "ERRO", m, vias, nome);
            AgenteVendas.log("Venda #" + idVenda + ": " + m);
        }
    }

    private static PrintService impressoraPadrao() {
        try { return PrintServiceLookup.lookupDefaultPrintService(); } catch (Throwable t) { return null; }
    }

    /** null = impressora pronta; senao a mensagem para o celular. */
    static String problema(PrintService ps) {
        if (ps == null) return "Nenhuma impressora padrao configurada no computador da loja.";
        String nome = ps.getName();
        try {
            PrinterIsAcceptingJobs aceita = ps.getAttribute(PrinterIsAcceptingJobs.class);
            if (aceita == PrinterIsAcceptingJobs.NOT_ACCEPTING_JOBS)
                return "Impressora " + nome + " desligada, fora de linha ou pausada.";
            PrinterState estado = ps.getAttribute(PrinterState.class);
            if (estado == PrinterState.STOPPED) return "Impressora " + nome + " parada (verifique papel, tampa ou erro).";
            PrinterStateReasons motivos = ps.getAttribute(PrinterStateReasons.class);
            if (motivos != null) {
                for (Map.Entry<PrinterStateReason, Severity> e : motivos.entrySet()) {
                    if (e.getValue() == Severity.ERROR) return "Impressora " + nome + " com erro: " + traduzir(e.getKey()) + ".";
                }
            }
        } catch (Throwable ignored) {
            // driver sem essas informacoes: segue e deixa o Windows decidir
        }
        return null;
    }

    private static String traduzir(Attribute motivo) {
        String m = String.valueOf(motivo);
        switch (m) {
            case "media-empty": case "media-needed": return "sem papel";
            case "media-jam": return "papel enroscado";
            case "door-open": case "cover-open": return "tampa aberta";
            case "toner-empty": case "marker-supply-empty": return "sem tinta/toner";
            case "paused": return "pausada";
            case "shutdown": case "offline": return "fora de linha";
            default: return m;
        }
    }

    private static void gravar(int idVenda, String status, String mensagem, int vias, String impressora) {
        SITUACAO.put(idVenda, mapa("status", status, "mensagem", mensagem, "vias", vias,
                "impressora", impressora == null ? "" : impressora, "hora", LocalDateTime.now().format(HORA)));
    }

    /** 1.16.1: no lugar de Map.of (Java 9+) - os clientes rodam Java 8. */
    private static Map<String, Object> mapa(Object... kv) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return java.util.Collections.unmodifiableMap(m);
    }
}
