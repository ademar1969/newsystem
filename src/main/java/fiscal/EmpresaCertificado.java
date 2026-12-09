package fiscal;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ============================================================================
 *  1.12.0 - EMPRESA PELO CERTIFICADO A1 (um lugar so para empresa + emitente)
 * ============================================================================
 *  - consultar(): le o .pfx (CNPJ, razao social, validade) e consulta Receita,
 *    SEFAZ (cadastro / IE, o mesmo dado do Sintegra), CEP, codigo IBGE e as
 *    coordenadas do mapa. Nao grava nada no banco: a tela preenche a ficha.
 *  - copiarCertificado(): copia o .pfx para a pasta do emitente.properties
 *    (C:/certificados/CNPJ.pfx), ficando tudo no mesmo lugar.
 *  - gravarEmitente(): grava no emitente.properties os dados da empresa
 *    (a tela Empresas e a unica que edita CNPJ, razao, IE, endereco etc.).
 * ============================================================================
 */
public final class EmpresaCertificado {

    private EmpresaCertificado() { }

    /** Tudo o que veio do certificado e das consultas. Campos vazios = nao encontrado. */
    public static final class Resultado {
        public String cnpj = "", razaoSocial = "", nomeFantasia = "", titular = "", validade = "";
        public boolean vencido;
        public String ie = "", im = "", crt = "", regime = "";
        public String logradouro = "", numero = "", complemento = "", bairro = "", cidade = "", uf = "", cep = "", ibge = "";
        public String telefone = "", email = "", situacao = "";
        public Double latitude, longitude;
        public boolean coordenadaAproximada;
        /** Caminho da copia do .pfx na pasta de certificados. */
        public String certCopia = "";
        /** Uma linha por etapa (OK / nao encontrado / erro) para mostrar ao usuario. */
        public final List<String> etapas = new ArrayList<>();
    }

    // ------------------------------------------------------------------ certificado

    /** Dados do certificado: {cnpj, nome (CN sem o CNPJ), validade dd/MM/yyyy, "1" se vencido}. Senha errada = excecao. */
    public static String[] lerCertificado(String caminho, String senha) throws Exception {
        File f = new File(caminho);
        if (!f.isFile()) throw new IllegalArgumentException("Arquivo nao encontrado: " + caminho);
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(f)) {
            ks.load(in, senha == null ? new char[0] : senha.toCharArray());
        } catch (java.io.IOException e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            if (m.contains("password") || m.contains("mac") || e.getCause() instanceof java.security.UnrecoverableKeyException)
                throw new IllegalArgumentException("Senha do certificado incorreta.");
            throw e;
        }
        X509Certificate cert = null;
        for (Enumeration<String> a = ks.aliases(); a.hasMoreElements(); ) {
            String alias = a.nextElement();
            if (ks.isKeyEntry(alias)) { cert = (X509Certificate) ks.getCertificate(alias); break; }
        }
        if (cert == null) throw new IllegalArgumentException("O arquivo nao tem certificado com chave privada.");
        String dn = cert.getSubjectX500Principal().getName();
        Matcher cn = Pattern.compile("CN=([^,]+)").matcher(dn);
        String nome = cn.find() ? cn.group(1).trim() : dn;
        String cnpj = "";
        int p = nome.lastIndexOf(':');
        if (p >= 0 && nome.substring(p + 1).replaceAll("\\D", "").length() == 14) {
            cnpj = nome.substring(p + 1).replaceAll("\\D", "");
            nome = nome.substring(0, p).trim();
        } else {
            Matcher m14 = Pattern.compile("(\\d{14})").matcher(dn);
            if (m14.find()) cnpj = m14.group(1);
        }
        Date validade = cert.getNotAfter();
        return new String[]{cnpj, nome, new SimpleDateFormat("dd/MM/yyyy").format(validade),
                validade.before(new Date()) ? "1" : ""};
    }

    /**
     * Le o certificado e consulta tudo. Nao grava no banco.
     * @param progresso recebe uma frase por etapa (pode ser null)
     */
    public static Resultado consultar(String caminho, String senha, Consumer<String> progresso) throws Exception {
        Consumer<String> log = progresso != null ? progresso : s -> { };
        Resultado r = new Resultado();

        log.accept("Lendo o certificado...");
        String[] c = lerCertificado(caminho, senha);
        r.cnpj = c[0];
        r.titular = c[1];
        r.razaoSocial = c[1];
        r.validade = c[2];
        r.vencido = !c[3].isEmpty();
        if (r.cnpj.length() != 14) throw new IllegalArgumentException("Nao foi possivel ler o CNPJ do certificado (e-CNPJ).");
        r.etapas.add("Certificado: " + r.titular + " - CNPJ " + consulta.DadosCnpj.formatarCnpj(r.cnpj)
                + (r.vencido ? " - VENCIDO em " : " - valido ate ") + r.validade);

        // copia para a pasta de certificados
        try {
            r.certCopia = copiarCertificado(new File(caminho), r.cnpj).getAbsolutePath().replace('\\', '/');
            r.etapas.add("Copia do certificado: " + r.certCopia);
        } catch (Exception e) {
            r.certCopia = new File(caminho).getAbsolutePath().replace('\\', '/');
            r.etapas.add("Copia do certificado: NAO FOI POSSIVEL (" + e.getMessage() + "). Fica o arquivo original.");
        }

        // Receita Federal
        log.accept("Consultando a Receita Federal...");
        try {
            consulta.DadosCnpj d = consulta.ConsultaCnpjService.consultar(r.cnpj);
            // empresario individual / MEI: a Receita mascara o CPF na razao social (***123456***) - fica o nome do certificado
            if (!vazio(d.razaoSocial) && !d.razaoSocial.contains("*")) r.razaoSocial = d.razaoSocial.trim().toUpperCase();
            r.nomeFantasia = nv(d.nomeFantasia).toUpperCase();
            r.logradouro = nv(d.logradouroCompleto()).toUpperCase();
            r.numero = nv(d.numero).toUpperCase();
            r.complemento = nv(d.complemento).toUpperCase();
            r.bairro = nv(d.bairro).toUpperCase();
            r.cidade = nv(d.cidade).toUpperCase();
            r.uf = nv(d.uf).toUpperCase();
            r.cep = nv(d.cep).replaceAll("\\D", "");
            r.ibge = nv(d.codigoIbge).replaceAll("\\D", "");
            r.telefone = nv(d.telefone);
            r.email = nv(d.email).toLowerCase();
            r.ie = nv(d.inscricaoEstadual).toUpperCase();
            r.crt = nv(d.crt());
            r.regime = nv(d.descricaoRegime());
            r.situacao = nv(d.situacao);
            r.etapas.add("Receita Federal: OK" + (r.situacao.isEmpty() ? "" : " - situacao " + r.situacao)
                    + (r.regime.isEmpty() ? "" : " - " + r.regime));
        } catch (Exception e) {
            r.etapas.add("Receita Federal: nao consultada (" + e.getMessage() + ")");
        }

        // SEFAZ: cadastro do contribuinte (a mesma base do Sintegra) - precisa do certificado valido
        if (r.uf.isEmpty()) r.uf = "SP";
        log.accept("Consultando a SEFAZ (Inscricao Estadual)...");
        if (r.vencido) {
            r.etapas.add("SEFAZ / Sintegra: nao consultada (certificado vencido). Confira a IE no botao Sintegra.");
        } else if (!cliente.ConsultaCadastroSefaz.ufAtendida(r.uf)) {
            r.etapas.add("SEFAZ / Sintegra: a UF " + r.uf + " nao tem a consulta. Confira a IE no botao Sintegra.");
        } else {
            try {
                servico.CertificadoA1Service cert = new servico.CertificadoA1Service();
                cert.carregarCertificadoA1(caminho, senha);
                cliente.ConsultaCadastroSefaz.Resultado s = cliente.ConsultaCadastroSefaz.consultar(r.uf, r.cnpj, cert);
                if (s.encontrou()) {
                    cliente.ConsultaCadastroSefaz.Contribuinte p = s.principal();
                    if (!vazio(p.ie)) r.ie = p.ie.trim().toUpperCase();
                    if (r.logradouro.isEmpty()) r.logradouro = nv(p.logradouro).toUpperCase();
                    if (r.numero.isEmpty()) r.numero = nv(p.numero).toUpperCase();
                    if (r.complemento.isEmpty()) r.complemento = nv(p.complemento).toUpperCase();
                    if (r.bairro.isEmpty()) r.bairro = nv(p.bairro).toUpperCase();
                    if (r.cidade.isEmpty()) r.cidade = nv(p.municipio).toUpperCase();
                    if (r.cep.isEmpty()) r.cep = nv(p.cep).replaceAll("\\D", "");
                    if (!CodigoMunicipio.valido(r.ibge) && CodigoMunicipio.valido(p.codMunicipio)) r.ibge = p.codMunicipio;
                    if (r.razaoSocial.isEmpty()) r.razaoSocial = nv(p.nome).toUpperCase();
                    r.etapas.add("SEFAZ / Sintegra: IE " + (vazio(p.ie) ? "(nao informada)" : p.ie) + " - " + p.situacaoTexto()
                            + (vazio(p.regime) ? "" : " - " + p.regime));
                } else {
                    r.etapas.add("SEFAZ / Sintegra: " + s.cStat + " - " + s.xMotivo);
                }
            } catch (Exception e) {
                r.etapas.add("SEFAZ / Sintegra: nao consultada (" + e.getMessage() + ")");
            }
        }

        // CEP (completa cidade, bairro e codigo IBGE)
        if (r.cep.length() == 8) {
            log.accept("Consultando o CEP...");
            try {
                consulta.CepService.Endereco e = consulta.CepService.consultar(r.cep);
                if (r.logradouro.isEmpty()) r.logradouro = nv(e.logradouro).toUpperCase();
                if (r.bairro.isEmpty()) r.bairro = nv(e.bairro).toUpperCase();
                if (r.cidade.isEmpty()) r.cidade = nv(e.cidade).toUpperCase();
                if (!CodigoMunicipio.valido(r.ibge) && CodigoMunicipio.valido(e.ibge)) r.ibge = e.ibge;
                r.etapas.add("CEP " + consulta.CepService.formatar(r.cep) + ": OK - " + nv(e.cidade).toUpperCase() + "/" + nv(e.uf).toUpperCase());
            } catch (Exception e) {
                r.etapas.add("CEP: nao consultado (" + e.getMessage() + ")");
            }
        }

        // codigo IBGE
        if (!CodigoMunicipio.valido(r.ibge)) {
            try { r.ibge = nv(CodigoMunicipio.resolver(r.cep, r.cidade, r.uf)); } catch (Exception ignorado) { r.ibge = ""; }
        }
        r.etapas.add(CodigoMunicipio.valido(r.ibge) ? "Codigo IBGE: " + r.ibge : "Codigo IBGE: NAO ENCONTRADO (digite na ficha)");

        // coordenadas para o mapa
        log.accept("Buscando as coordenadas do endereco (mapa)...");
        double[] g = coordenadas(r.logradouro, r.numero, r.bairro, r.cidade, r.uf, r.cep);
        if (g != null) {
            r.latitude = g[0];
            r.longitude = g[1];
            r.coordenadaAproximada = g.length > 2 && g[2] > 0;
            r.etapas.add("Mapa: " + fmt(g[0]) + ", " + fmt(g[1]) + (r.coordenadaAproximada ? " (aproximado: centro da cidade)" : ""));
        } else {
            r.etapas.add("Mapa: coordenadas nao encontradas");
        }
        return r;
    }

    /** Coordenada {lat, lon, aproximado} pelo OpenStreetMap / BrasilAPI (mesma busca do Mapa). Null se nao achou. */
    public static double[] coordenadas(String rua, String numero, String bairro, String cidade, String uf, String cep) {
        String r = nv(rua) + (vazio(numero) ? "" : ", " + numero.trim());
        return visao.MapaEquipamentos.coordenadaEndereco(r, nv(bairro), nv(cidade), nv(uf), nv(cep).replaceAll("\\D", ""));
    }

    public static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.6f", v);
    }

    // ------------------------------------------------------------------ copia do certificado

    /** Pasta de certificados: a mesma do emitente.properties (padrao C:/certificados). */
    public static File pastaCertificados() {
        File destino = ArquivoEmitente.destinoGravacao().getAbsoluteFile();
        File pasta = destino.getParentFile();
        return pasta != null ? pasta : new File("C:/certificados");
    }

    /**
     * Copia o .pfx para pastaCertificados()/CNPJ.pfx. Se ja for esse arquivo, nao copia.
     * Se ja existir outro com o mesmo nome (certificado renovado), o antigo vira CNPJ_ate_AAAAMMDD.pfx.
     */
    public static File copiarCertificado(File origem, String cnpj) throws Exception {
        File pasta = pastaCertificados();
        if (!pasta.exists() && !pasta.mkdirs()) throw new IllegalStateException("nao foi possivel criar " + pasta);
        File destino = new File(pasta, cnpj + ".pfx");
        if (destino.getCanonicalFile().equals(origem.getCanonicalFile())) return destino;
        if (destino.isFile()) {
            if (java.util.Arrays.equals(Files.readAllBytes(destino.toPath()), Files.readAllBytes(origem.toPath()))) return destino;
            String data = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date(destino.lastModified()));
            Files.move(destino.toPath(), new File(pasta, cnpj + "_ate_" + data + ".pfx").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.copy(origem.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return destino;
    }

    // ------------------------------------------------------------------ emitente.properties

    /** CNPJ e filial do emitente deste computador (do emitente.properties). {cnpj, filial}; vazios se nao houver. */
    public static String[] emitenteAtual() {
        Properties p = ArquivoEmitente.lerSeExistir();
        return new String[]{nv(p.getProperty("CNPJ_EMITENTE")).replaceAll("\\D", ""), nv(p.getProperty("FILIAL_EMITENTE"))};
    }

    /**
     * Rua e numero do jeito que a NF-e pede, a partir das colunas da tabela empresa:
     * logradouro = rua; endereco = "numero, complemento". Aceita tambem o formato do Primeiro Acesso
     * ("RUA X, 123" nos dois campos) e o endereco partido ("AVENIDA" + "RIO DE JANEIRO, 7").
     * Devolve {rua, numero, complemento}.
     */
    public static String[] separarEndereco(String logradouro, String endereco) {
        String l = nv(logradouro), e = nv(endereco);
        if (e.equalsIgnoreCase(l)) e = "";
        // 1.22.2: "KM 12" tambem e numero (a tela Empresas grava "numero, complemento")
        if (!e.isEmpty() && (Character.isDigit(e.charAt(0)) || e.toUpperCase().matches("^(S/?N\\b|SN\\b|KM\\s*\\d).*"))) {
            int v = e.indexOf(',');
            return new String[]{l, v < 0 ? e : e.substring(0, v).trim(), v < 0 ? "" : e.substring(v + 1).trim()};
        }
        String tudo = (l + " " + e).trim();
        Matcher m = Pattern.compile("^(.*?),\\s*(?:N[º°O.]?\\s*)?(\\d+[A-Z]?|S/?N)\\s*(?:[,-]\\s*(.*))?$", Pattern.CASE_INSENSITIVE).matcher(tudo);
        if (m.matches()) return new String[]{m.group(1).trim(), m.group(2).trim().toUpperCase(), nv(m.group(3))};
        // 1.22.2: numero no fim da rua, sem virgula ("RUA ANTIGA 99"), igual ao cadastro de clientes
        Matcher f = Pattern.compile("^(\\S+\\s+.*?\\S)\\s+(?:N[º°O.]?\\s*)?((?:KM\\s*)?\\d+[A-Z]?)$", Pattern.CASE_INSENSITIVE).matcher(tudo);
        if (f.matches()) return new String[]{f.group(1).trim(), f.group(2).toUpperCase(), ""};
        return new String[]{tudo, "", ""};
    }

    /** Dados da empresa para gravar no emitente.properties (as chaves do emitente). */
    public static Map<String, String> chavesDoEmitente(visao.ManutencaoEmpresa.Empresa e) {
        Map<String, String> v = new LinkedHashMap<>();
        String[] end = separarEndereco(e.logradouro, e.endereco);
        String uf = nv(e.uf).toUpperCase();
        v.put("CNPJ_EMITENTE", nv(e.cnpj).replaceAll("\\D", ""));
        v.put("FILIAL_EMITENTE", nv(e.codigoFilial));
        v.put("NOME_EMITENTE", nv(e.razaoSocial));
        v.put("IE_EMITENTE", nv(e.inscricaoEstadual).replaceAll("[.\\-/]", ""));
        v.put("IM", nv(e.inscricaoMunicipal));
        if (!vazio(e.crt)) v.put("CRT", e.crt.trim());
        v.put("ENDERECO", end[0]);
        v.put("NRO", end[1].isEmpty() ? "S/N" : end[1]);
        v.put("BAIRRO", nv(e.bairro));
        v.put("MUNICIPIO", nv(e.cidade));
        v.put("COD_MUNICIPIO", nv(e.codMunicipio));
        v.put("UF", uf);
        v.put("CODIGO_UF", uf.isEmpty() ? "" : nv(fiscal.sefaz.WebServicesSefaz.codigoUf(uf)));
        v.put("CEP", nv(e.cep).replaceAll("\\D", ""));
        v.put("FONE", nv(e.telefone).replaceAll("\\D", ""));
        if (!vazio(e.certArquivo)) {
            v.put("CERT_PATH", e.certArquivo.trim().replace('\\', '/'));
            v.put("CERT_PASSWORD", nv(e.certSenha));
        }
        return v;
    }

    /** Grava a empresa como emitente deste computador e recarrega a configuracao fiscal. */
    public static File gravarEmitente(visao.ManutencaoEmpresa.Empresa e) throws Exception {
        File f = ArquivoEmitente.gravar(chavesDoEmitente(e));
        try {
            ConfigFiscal.recarregar();
        } catch (Throwable ignorada) {
            // a validacao completa aparece na emissao
        }
        return f;
    }

    // ------------------------------------------------------------------ util

    private static boolean vazio(String s) { return s == null || s.trim().isEmpty(); }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
