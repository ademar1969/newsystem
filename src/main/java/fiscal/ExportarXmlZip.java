package fiscal;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Gera um ZIP com os XMLs fiscais da pasta PASTA_NFCE/CNPJ/xml (para o contador):
 *   NFe/             chave-nfe.xml          (NF-e modelo 55 autorizadas)
 *   NFCe/            chave-nfce.xml         (NFC-e modelo 65 autorizadas)
 *   Cancelamentos/   chave-cancelamento.xml
 *   CartaCorrecao/   chave-cce-*.xml
 *   Inutilizacoes/   INUT_*.xml
 *   RESUMO.txt       quantidades e notas autorizadas no banco SEM XML na pasta
 *
 * O periodo e por mes de emissao (vem da propria chave de acesso: posicoes AAMM).
 */
public final class ExportarXmlZip {

    private ExportarXmlZip() { }

    public static final class Opcoes {
        public int anoMesIni;   // ex.: 202610
        public int anoMesFim;   // ex.: 202611
        public boolean nfe = true, nfce = true, cancelamentos = true, cce = true, inutilizacoes = true;
        /** 1.12.0: junta também a pasta FISCAL (servidor e local: CNPJ/AAAA/MM/NF-E|NFCE), com as notas de todos os caixas. */
        public boolean incluirPastaFiscal;
    }

    public static final class Resultado {
        public File zip;
        public int nfe, nfce, cancelamentos, cce, inutilizacoes;
        public final List<String> faltando = new ArrayList<>();
        /** Preenchido se nao deu para conferir no banco. */
        public String avisoBanco = "";
        public int total() { return nfe + nfce + cancelamentos + cce + inutilizacoes; }
        public String resumo() {
            return total() + " XML(s): " + nfe + " NF-e, " + nfce + " NFC-e, " + cancelamentos + " cancelamento(s), " + cce
                    + " carta(s) de correcao, " + inutilizacoes + " inutilizacao(oes)."
                    + (faltando.isEmpty() ? "" : "  ATENCAO: " + faltando.size() + " nota(s) autorizada(s) sem XML na pasta.")
                    + (avisoBanco.isEmpty() ? "" : "  (" + avisoBanco + ")");
        }
    }

    private static final Pattern CHAVE = Pattern.compile("^(\\d{44})-(nfe|nfce|cancelamento|cce-.+)\\.xml$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DH = Pattern.compile("<dh(?:RecbtoInut|Recbto)>(\\d{4})-(\\d{2})");

    public static Path pastaXml() throws Exception {
        ConfigFiscal.carregar();
        return Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE, "xml");
    }

    public static String nomeSugerido(Opcoes o) {
        String cnpj = ConfigFiscal.CNPJ_EMITENTE == null ? "" : ConfigFiscal.CNPJ_EMITENTE;
        return "XML_" + cnpj + "_" + o.anoMesIni + (o.anoMesFim != o.anoMesIni ? "_a_" + o.anoMesFim : "") + ".zip";
    }

    public static Resultado gerar(Opcoes o, File destino) throws Exception {
        if (o.anoMesFim < o.anoMesIni) { int x = o.anoMesIni; o.anoMesIni = o.anoMesFim; o.anoMesFim = x; }
        Path pasta = pastaXml();
        File[] arquivos = pasta.toFile().listFiles();
        if (arquivos == null && !o.incluirPastaFiscal) throw new Exception("Pasta dos XMLs nao encontrada: " + pasta);
        if (arquivos == null) arquivos = new File[0];
        if (o.incluirPastaFiscal) arquivos = juntarPastaFiscal(arquivos, o);
        java.util.Arrays.sort(arquivos, java.util.Comparator.comparing(File::getName));

        Resultado r = new Resultado();
        r.zip = destino;
        Set<String> chavesComXml = new HashSet<>();
        TreeMap<String, Integer> porMes = new TreeMap<>();
        File temp = new File(destino.getAbsolutePath() + ".tmp");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            for (File f : arquivos) {
                if (!f.isFile()) continue;
                String nome = f.getName();
                String dirZip = null;
                int anoMes;
                Matcher m = CHAVE.matcher(nome);
                if (m.matches()) {
                    String chave = m.group(1), tipo = m.group(2).toLowerCase();
                    anoMes = 200000 + Integer.parseInt(chave.substring(2, 6));   // AAMM da chave -> 20AAMM
                    if (anoMes < o.anoMesIni || anoMes > o.anoMesFim) continue;
                    String modelo = chave.substring(20, 22);
                    if (tipo.equals("nfe") || tipo.equals("nfce")) {
                        boolean nfce = "65".equals(modelo);
                        if (nfce ? !o.nfce : !o.nfe) continue;
                        dirZip = nfce ? "NFCe" : "NFe";
                        if (nfce) r.nfce++; else r.nfe++;
                        chavesComXml.add(chave);
                    } else if (tipo.equals("cancelamento")) {
                        if (!o.cancelamentos) continue;
                        dirZip = "Cancelamentos";
                        r.cancelamentos++;
                    } else {
                        if (!o.cce) continue;
                        dirZip = "CartaCorrecao";
                        r.cce++;
                    }
                } else if (nome.toUpperCase().startsWith("INUT_") && nome.toLowerCase().endsWith(".xml")) {
                    if (!o.inutilizacoes) continue;
                    anoMes = anoMesDoArquivo(f);
                    if (anoMes < o.anoMesIni || anoMes > o.anoMesFim) continue;
                    dirZip = "Inutilizacoes";
                    r.inutilizacoes++;
                } else {
                    continue;
                }
                porMes.merge(String.valueOf(anoMes), 1, Integer::sum);
                ZipEntry e = new ZipEntry(dirZip + "/" + nome);
                e.setTime(f.lastModified());
                zip.putNextEntry(e);
                Files.copy(f.toPath(), zip);
                zip.closeEntry();
            }

            // notas autorizadas no banco sem XML na pasta (o contador precisa saber)
            conferirBanco(o, chavesComXml, r);

            StringBuilder s = new StringBuilder();
            s.append("XMLs fiscais - CNPJ ").append(ConfigFiscal.CNPJ_EMITENTE).append(" - ").append(ConfigFiscal.NOME_EMITENTE).append("\r\n");
            s.append("Periodo (mes de emissao): ").append(mesTxt(o.anoMesIni)).append(o.anoMesFim != o.anoMesIni ? " a " + mesTxt(o.anoMesFim) : "")
                    .append("\r\nGerado em ").append(new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date()))
                    .append(" a partir de ").append(pasta).append("\r\n\r\n");
            s.append("NF-e (modelo 55) .......... ").append(r.nfe).append("\r\n");
            s.append("NFC-e (modelo 65) ......... ").append(r.nfce).append("\r\n");
            s.append("Cancelamentos ............. ").append(r.cancelamentos).append("\r\n");
            s.append("Cartas de correcao ........ ").append(r.cce).append("\r\n");
            s.append("Inutilizacoes ............. ").append(r.inutilizacoes).append("\r\n");
            if (porMes.size() > 1) {
                s.append("\r\nPor mes:\r\n");
                for (java.util.Map.Entry<String, Integer> e : porMes.entrySet()) {
                    s.append("  ").append(mesTxt(Integer.parseInt(e.getKey()))).append(": ").append(e.getValue()).append(" arquivo(s)\r\n");
                }
            }
            if (!r.avisoBanco.isEmpty()) s.append("\r\n").append(r.avisoBanco).append("\r\n");
            if (!r.faltando.isEmpty()) {
                s.append("\r\nATENCAO - notas AUTORIZADAS no sistema SEM o XML neste ZIP (").append(r.faltando.size()).append("):\r\n");
                for (String l : r.faltando) s.append("  ").append(l).append("\r\n");
                s.append("Use Agentes > Agente de Sequencia > \"Gerar XMLs que faltam\" (no computador que emitiu) e gere o ZIP de novo.\r\n");
            }
            zip.putNextEntry(new ZipEntry("RESUMO.txt"));
            zip.write(s.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        if (destino.exists() && !destino.delete()) throw new Exception("Nao foi possivel substituir " + destino);
        if (!temp.renameTo(destino)) {
            Files.copy(temp.toPath(), destino.toPath());
            temp.delete();
        }
        return r;
    }

    /**
     * 1.12.0: soma aos XMLs locais os da pasta FISCAL (servidor e local) dos meses do período, sem repetir o nome.
     * O ZIP do envio ao contador sai de um só computador: assim ele leva as notas emitidas em todos os caixas.
     */
    private static File[] juntarPastaFiscal(File[] locais, Opcoes o) {
        java.util.LinkedHashMap<String, File> porNome = new java.util.LinkedHashMap<>();
        for (File f : locais) if (f.isFile()) porNome.put(f.getName().toLowerCase(), f);
        Set<String> bases = new java.util.LinkedHashSet<>();
        if (XmlMensal.servidorDisponivel()) bases.add(XmlMensal.baseServidor());
        bases.add(XmlMensal.baseLocal());
        String cnpj = ConfigFiscal.CNPJ_EMITENTE == null ? "" : ConfigFiscal.CNPJ_EMITENTE;
        for (String base : bases) {
            for (int am = o.anoMesIni; am <= o.anoMesFim; am = (am % 100 == 12) ? am + 89 : am + 1) {
                for (String tipo : new String[]{"NF-E", "NFCE"}) {
                    File d = Paths.get(base, cnpj, String.valueOf(am / 100), String.format("%02d", am % 100), tipo).toFile();
                    File[] fs = d.listFiles();
                    if (fs == null) continue;
                    for (File f : fs) {
                        if (f.isFile()) porNome.putIfAbsent(f.getName().toLowerCase(), f);
                    }
                }
            }
        }
        return porNome.values().toArray(new File[0]);
    }

    // ==================================================================
    // JUNTAR XMLs ESPALHADOS (PASTA_NFCE vazia/relativa gravava na pasta de onde o sistema foi aberto)
    // ==================================================================

    public static final class ResultadoJuntar {
        public final List<String> pastas = new ArrayList<>();
        public int xmls, enviados, pdfs, organizados;
        public int total() { return xmls + enviados + pdfs; }
        public String resumo() {
            String org = organizados > 0 ? " " + organizados + " XML(s) copiado(s) para a pasta fiscal (" + XmlMensal.baseEmUso() + ")." : "";
            if (pastas.isEmpty()) return "Nenhuma outra pasta com XMLs deste CNPJ foi encontrada neste computador." + org;
            return pastas.size() + " pasta(s) encontrada(s); copiados " + xmls + " XML(s) autorizado(s)/eventos, "
                    + enviados + " XML(s) enviado(s) e " + pdfs + " DANFE(s) para " + pastaOficial() + "." + org;
        }
    }

    private static String pastaOficial() {
        return Paths.get(ConfigFiscal.PASTA_NFCE, ConfigFiscal.CNPJ_EMITENTE).toString();
    }

    private static final Set<String> PULAR = new HashSet<>(java.util.Arrays.asList(
            "windows", "program files", "program files (x86)", "programdata", "$recycle.bin", "system volume information",
            "appdata", "recovery", "perflogs", "config.msi", "node_modules", ".git", ".idea", ".m2", "generated-sources",
            "inetpub", "mysql", "amd", "intel", "nvidia"));

    /**
     * Procura neste computador pastas com o nome do CNPJ do emitente (fora da pasta oficial) e COPIA para a
     * pasta oficial (PASTA_NFCE/CNPJ) o que faltar: xml/*.xml, *_enviado.xml / *_retorno.log e DANFE_*.pdf.
     * Nao apaga nada nas pastas encontradas.
     */
    public static ResultadoJuntar juntarEspalhados() throws Exception {
        ConfigFiscal.carregar();
        String cnpj = ConfigFiscal.CNPJ_EMITENTE;
        if (cnpj == null || cnpj.isEmpty()) throw new Exception("CNPJ do emitente nao configurado.");
        File oficial = new File(pastaOficial()).getCanonicalFile();
        File oficialXml = new File(oficial, "xml");

        // onde procurar (cada uma ate 3 niveis abaixo)
        List<File> raizes = new ArrayList<>();
        File sis = ArquivoEmitente.pastaDoSistema();
        if (sis != null) { raizes.add(sis); if (sis.getParentFile() != null) raizes.add(sis.getParentFile()); }
        raizes.add(new File(System.getProperty("user.dir")));
        File home = new File(System.getProperty("user.home"));
        raizes.add(new File(home, "Desktop"));
        raizes.add(new File(home, "OneDrive" + File.separator + "Desktop"));
        raizes.add(new File(home, "Documents"));
        raizes.add(new File(home, "Downloads"));
        raizes.add(home);
        raizes.add(new File("C:/nfce"));
        if (ConfigFiscal.PASTA_NFCE_INFORMADA != null && !ConfigFiscal.PASTA_NFCE_INFORMADA.trim().isEmpty()) {
            raizes.add(new File(ConfigFiscal.PASTA_NFCE_INFORMADA.trim()));
        }
        for (File d : File.listRoots()) raizes.add(d);

        Set<String> vistas = new HashSet<>();
        List<File> achadas = new ArrayList<>();
        int[] visitadas = {0};
        for (File r : raizes) procurar(r, cnpj, 0, vistas, achadas, visitadas, oficial);

        ResultadoJuntar res = new ResultadoJuntar();
        for (File d : achadas) {
            int antes = res.total();
            File[] xml = new File(d, "xml").listFiles();
            if (xml != null) {
                for (File f : xml) {
                    if (f.isFile() && f.getName().toLowerCase().endsWith(".xml") && copiarSeFaltar(f, new File(oficialXml, f.getName()))) res.xmls++;
                }
            }
            File[] fs = d.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (!f.isFile()) continue;
                    String n = f.getName();
                    if (n.endsWith("_enviado.xml") || n.endsWith("_retorno.log")) {
                        if (copiarSeFaltar(f, new File(oficial, n))) res.enviados++;
                    } else if (n.startsWith("DANFE_") && n.toLowerCase().endsWith(".pdf")) {
                        if (copiarSeFaltar(f, new File(oficial, n))) res.pdfs++;
                    }
                }
            }
            res.pastas.add(d.getAbsolutePath() + " (" + (res.total() - antes) + " arquivo(s) copiado(s))");
        }
        res.organizados = XmlMensal.organizarExistentes();
        return res;
    }

    private static void procurar(File dir, String cnpj, int nivel, Set<String> vistas, List<File> achadas, int[] visitadas, File oficial) {
        if (dir == null || nivel > 3 || visitadas[0] > 40_000) return;
        File can;
        try { can = dir.getCanonicalFile(); } catch (Exception e) { return; }
        if (!can.isDirectory() || !vistas.add(can.getPath().toLowerCase())) return;
        visitadas[0]++;
        File[] filhos = can.listFiles(File::isDirectory);
        if (filhos == null) return;
        for (File f : filhos) {
            String n = f.getName();
            if (n.equals(cnpj)) {
                try {
                    File c = f.getCanonicalFile();
                    if (!c.equals(oficial) && vistas.add(c.getPath().toLowerCase())) achadas.add(c);
                } catch (Exception ignored) { }
                continue;
            }
            if (PULAR.contains(n.toLowerCase()) || n.startsWith(".")) continue;
            procurar(f, cnpj, nivel + 1, vistas, achadas, visitadas, oficial);
        }
    }

    private static boolean copiarSeFaltar(File de, File para) {
        try {
            if (para.exists()) return false;
            Files.createDirectories(para.toPath().getParent());
            Files.copy(de.toPath(), para.toPath(), java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Mes de uma inutilizacao: data de recebimento dentro do XML; senao, a data do arquivo. */
    private static int anoMesDoArquivo(File f) {
        try {
            String x = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = DH.matcher(x);
            if (m.find()) return Integer.parseInt(m.group(1)) * 100 + Integer.parseInt(m.group(2));
        } catch (Exception ignored) { }
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(f.lastModified());
        return c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH) + 1;
    }

    private static void conferirBanco(Opcoes o, Set<String> chavesComXml, Resultado r) {
        if (!o.nfe && !o.nfce) return;
        Calendar ini = Calendar.getInstance();
        ini.clear();
        ini.set(o.anoMesIni / 100, o.anoMesIni % 100 - 1, 1);
        Calendar fim = Calendar.getInstance();
        fim.clear();
        fim.set(o.anoMesFim / 100, o.anoMesFim % 100 - 1, 1);
        fim.add(Calendar.MONTH, 1);
        try (Connection c = util.Conexao.getConexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT MODELO, SERIE, NUMERO, CHAVE FROM nfce_notas WHERE STATUS IN ('AUTORIZADA','CANCELADA') "
                        + "AND CHAVE IS NOT NULL AND DATA_EMISSAO >= ? AND DATA_EMISSAO < ? ORDER BY MODELO, SERIE, NUMERO")) {
            util.DataBanco.definir(ps, 1, new Timestamp(ini.getTimeInMillis()));
            util.DataBanco.definir(ps, 2, new Timestamp(fim.getTimeInMillis()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String modelo = rs.getString(1).trim();
                    String chave = rs.getString(4).trim();
                    if ("65".equals(modelo) ? !o.nfce : !o.nfe) continue;
                    if (chave.length() != 44 || chavesComXml.contains(chave)) continue;
                    // 1.12.0: so as notas deste emitente (o banco pode ter notas de outro CNPJ)
                    if (ConfigFiscal.CNPJ_EMITENTE != null && ConfigFiscal.CNPJ_EMITENTE.length() == 14
                            && !chave.substring(6, 20).equals(ConfigFiscal.CNPJ_EMITENTE)) continue;
                    int anoMes = 200000 + Integer.parseInt(chave.substring(2, 6));
                    if (anoMes < o.anoMesIni || anoMes > o.anoMesFim) continue;
                    r.faltando.add(("65".equals(modelo) ? "NFC-e " : "NF-e ") + rs.getInt(3) + " serie " + rs.getInt(2) + "  chave " + chave);
                }
            }
        } catch (Exception e) {
            r.avisoBanco = "nao foi possivel conferir no banco as notas sem XML: " + e.getMessage();
        }
    }

    private static String mesTxt(int anoMes) {
        return String.format("%02d/%04d", anoMes % 100, anoMes / 100);
    }
}
