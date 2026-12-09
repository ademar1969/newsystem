package fiscal;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copia organizada dos XMLs fiscais (1.9.9: pasta FISCAL, de preferência no SERVIDOR):
 *
 *     PASTA_FISCAL / CNPJ / ANO / MES / NF-E | NFCE / chave-nfe.xml
 *     ex.: X:/FISCAL/39535064000122/2026/11/NFCE/3526113953...-nfce.xml
 *
 * - CNPJ, ano, mês e modelo (55 = NF-E, 65 = NFCE) vêm da própria chave. As pastas são criadas na hora.
 * - PASTA_FISCAL (Configuração do Emitente > Parâmetros) é a pasta do servidor: a unidade mapeada (ex.: X:/FISCAL)
 *   ou o caminho de rede. Em branco = grava só na pasta local.
 * - Se o servidor não estiver acessível (unidade não mapeada / rede fora), grava em PASTA_FISCAL_LOCAL
 *   (padrão C:/FISCAL) na MESMA estrutura; depois enviarPendentes() copia para o servidor (a cópia local fica).
 * - A pasta de sempre (PASTA_NFCE/CNPJ/xml) continua sendo gravada: DANFE, reimpressão e ZIP usam ela.
 * - Nunca lança erro (a emissão não pode falhar por causa da cópia).
 */
public final class XmlMensal {

    private static final Pattern CHAVE = Pattern.compile("^(\\d{44})-.+\\.xml$", Pattern.CASE_INSENSITIVE);
    private XmlMensal() { }

    // ------------------------------------------------------------------ configuração (Configuração do Emitente > Parâmetros)

    /** Pasta FISCAL no servidor (PASTA_FISCAL do emitente.properties). Vazio = não configurada (grava só no local). */
    public static String baseServidor() {
        try { ConfigFiscal.carregar(); } catch (Throwable ignorado) { }
        return ConfigFiscal.PASTA_FISCAL == null ? "" : ConfigFiscal.PASTA_FISCAL.trim().replace('\\', '/');
    }

    /** Pasta FISCAL local, usada quando o servidor não está acessível (PASTA_FISCAL_LOCAL; padrão C:/FISCAL). */
    public static String baseLocal() {
        try { ConfigFiscal.carregar(); } catch (Throwable ignorado) { }
        String v = ConfigFiscal.PASTA_FISCAL_LOCAL == null ? "" : ConfigFiscal.PASTA_FISCAL_LOCAL.trim();
        return (v.isEmpty() ? "C:/FISCAL" : v).replace('\\', '/');
    }

    /** O servidor está acessível? (configurado, a unidade / compartilhamento existe e dá para criar a pasta FISCAL) */
    public static boolean servidorDisponivel() {
        try {
            if (baseServidor().isEmpty()) return false;
            File base = new File(baseServidor());
            if (base.isDirectory()) return base.canWrite();
            File pai = base.getParentFile();
            if (pai == null || !pai.exists()) return false;   // ex.: X:\ não mapeado
            return base.mkdirs();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Base em uso agora: servidor se acessível, senão a local. */
    public static String baseEmUso() {
        return servidorDisponivel() ? baseServidor() : baseLocal();
    }

    // ------------------------------------------------------------------ caminhos

    /** "NF-E" (modelo 55) ou "NFCE" (modelo 65), pela chave. */
    public static String tipo(String chave) {
        return "65".equals(chave.substring(20, 22)) ? "NFCE" : "NF-E";
    }

    /** Pasta relativa da chave: CNPJ/AAAA/MM/NF-E|NFCE. */
    public static Path relativa(String chave) {
        String cnpj = chave.substring(6, 20);           // CNPJ do emitente, de dentro da chave
        String ano = "20" + chave.substring(2, 4);
        String mes = chave.substring(4, 6);
        return Paths.get(cnpj, ano, mes, tipo(chave));
    }

    /** Pasta da chave na base em uso agora (servidor ou local). Não cria. */
    public static Path pasta(String chave) {
        return Paths.get(baseEmUso()).resolve(relativa(chave));
    }

    // ------------------------------------------------------------------ gravação

    /** Grava o conteúdo na pasta do mês. Devolve o arquivo, ou null se não deu (o motivo vai para o console). */
    public static File gravar(String chave, String nomeArquivo, String conteudo) {
        if (chave == null || !chave.matches("\\d{44}") || conteudo == null || conteudo.isEmpty()) return null;
        try {
            Path p = pasta(chave);
            Files.createDirectories(p);
            Path arq = p.resolve(nomeArquivo);
            Files.write(arq, conteudo.getBytes(StandardCharsets.UTF_8));
            return arq.toFile();
        } catch (Throwable t) {
            // servidor caiu no meio: tenta a local
            try {
                Path p = Paths.get(baseLocal()).resolve(relativa(chave));
                Files.createDirectories(p);
                Path arq = p.resolve(nomeArquivo);
                Files.write(arq, conteudo.getBytes(StandardCharsets.UTF_8));
                return arq.toFile();
            } catch (Throwable t2) {
                System.err.println("[XML] Copia fiscal de " + nomeArquivo + " nao gravada: " + t2.getMessage());
                return null;
            }
        }
    }

    /** Copia um XML já existente (nome começando pela chave) para a pasta fiscal, se ainda não estiver lá. */
    public static boolean copiar(File origem) {
        return copiar(origem, baseEmUso());
    }

    private static boolean copiar(File origem, String base) {
        try {
            Matcher m = CHAVE.matcher(origem.getName());
            if (!m.matches()) return false;
            Path p = Paths.get(base).resolve(relativa(m.group(1)));
            Path destino = p.resolve(origem.getName());
            if (Files.exists(destino)) return false;
            Files.createDirectories(p);
            Files.copy(origem.toPath(), destino, StandardCopyOption.COPY_ATTRIBUTES);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ organizar / enviar

    /** XMLs de todas as empresas em PASTA_NFCE/<CNPJ>/xml (com nome começando pela chave). */
    private static List<File> xmlsDoSistema(long desde) {
        List<File> l = new ArrayList<>();
        ConfigFiscal.carregar();
        File raiz = new File(ConfigFiscal.PASTA_NFCE);
        File[] empresas = raiz.listFiles(File::isDirectory);
        if (empresas == null) return l;
        for (File emp : empresas) {
            File[] fs = new File(emp, "xml").listFiles();
            if (fs == null) continue;
            for (File f : fs) if (f.isFile() && CHAVE.matcher(f.getName()).matches() && f.lastModified() >= desde) l.add(f);
        }
        return l;
    }

    /** Organizar automático (agente / ZIP): só os XMLs dos últimos 45 dias, para não varrer a rede toda vez. */
    public static int organizarExistentes() {
        return organizar(45, null)[0];
    }

    /**
     * Copia para a pasta fiscal os XMLs do sistema que ainda não estão lá.
     * @param dias   só os modificados nos últimos N dias (0 = todos)
     * @param log    recebe mensagens de andamento (pode ser null)
     * @return {copiados, já existiam, total analisado}
     */
    public static int[] organizar(int dias, java.util.function.Consumer<String> log) {
        int[] r = new int[3];
        try {
            long desde = dias <= 0 ? 0 : System.currentTimeMillis() - dias * 86_400_000L;
            String base = baseEmUso();
            List<File> l = xmlsDoSistema(desde);
            r[2] = l.size();
            if (log != null) log.accept(l.size() + " XML(s) no sistema; destino: " + base);
            for (File f : l) {
                if (copiar(f, base)) r[0]++; else r[1]++;
                if (log != null && (r[0] + r[1]) % 500 == 0) log.accept("... " + (r[0] + r[1]) + " de " + l.size());
            }
        } catch (Throwable t) {
            if (log != null) log.accept("Erro: " + t.getMessage());
        }
        return r;
    }

    /**
     * Copia para o servidor o que foi gravado na pasta local enquanto ele estava fora.
     * 1.9.9: NADA é apagado do local (a cópia em C:/FISCAL fica). O que já foi confirmado no servidor vai para a lista
     * "_enviados_servidor.txt" (na pasta local), para não ser conferido de novo a cada envio.
     * @return {enviados, já existiam no servidor, falhas} ou null se o servidor não está acessível
     */
    public static int[] enviarPendentes(java.util.function.Consumer<String> log) {
        if (!servidorDisponivel()) return null;
        Path local = Paths.get(baseLocal()), servidor = Paths.get(baseServidor());
        try {
            if (local.toAbsolutePath().normalize().equals(servidor.toAbsolutePath().normalize())) return new int[3];
        } catch (Throwable ignored) { }
        int[] r = new int[3];
        if (!Files.isDirectory(local)) return r;
        java.util.Set<String> enviados = lerEnviados(local);
        List<String> novos = new ArrayList<>();
        for (Path p : pendentes(local, enviados)) {
            String rel = local.relativize(p).toString().replace('\\', '/');
            try {
                Path destino = servidor.resolve(local.relativize(p));
                if (Files.exists(destino) && Files.size(destino) == Files.size(p)) {
                    r[1]++;
                } else {
                    Files.createDirectories(destino.getParent());
                    Files.copy(p, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                    r[0]++;
                }
                if (Files.size(destino) == Files.size(p)) novos.add(rel);   // confirmado no servidor
            } catch (Throwable t) {
                r[2]++;
                if (log != null) log.accept("Falha: " + p + " (" + t.getMessage() + ")");
            }
        }
        if (!novos.isEmpty()) {
            try {
                Files.write(local.resolve(LISTA_ENVIADOS), novos, StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            } catch (Throwable t) {
                if (log != null) log.accept("Não foi possível atualizar a lista de enviados: " + t.getMessage());
            }
        }
        return r;
    }

    /** Lista (na pasta local) dos arquivos já confirmados no servidor. */
    private static final String LISTA_ENVIADOS = "_enviados_servidor.txt";

    private static java.util.Set<String> lerEnviados(Path local) {
        java.util.Set<String> s = new java.util.HashSet<>();
        try {
            Path f = local.resolve(LISTA_ENVIADOS);
            if (Files.exists(f)) for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) if (!l.trim().isEmpty()) s.add(l.trim());
        } catch (Throwable ignored) { }
        return s;
    }

    /** Arquivos XML da pasta local que ainda não foram confirmados no servidor. */
    private static List<Path> pendentes(Path local, java.util.Set<String> enviados) {
        List<Path> l = new ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.walk(local)) {
            for (Path p : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                if (p.getFileName().toString().equals(LISTA_ENVIADOS)) continue;
                if (!enviados.contains(local.relativize(p).toString().replace('\\', '/'))) l.add(p);
            }
        } catch (Throwable ignored) { }
        return l;
    }

    /** Quantos arquivos da pasta local ainda não foram para o servidor. */
    public static int pendentesLocais() {
        Path local = Paths.get(baseLocal());
        if (!Files.isDirectory(local) || baseServidor().isEmpty()) return 0;
        try {
            if (local.toAbsolutePath().normalize().equals(Paths.get(baseServidor()).toAbsolutePath().normalize())) return 0;
        } catch (Throwable ignored) { }
        return pendentes(local, lerEnviados(local)).size();
    }
}
