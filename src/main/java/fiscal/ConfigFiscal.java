package fiscal;

import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Configuracoes fiscais lidas do arquivo emitente.properties
 * (mesmo arquivo e mesmas chaves usadas no sistema antigo, com algumas chaves novas).
 *
 * O arquivo e de CADA CLIENTE: o local nao e mais fixo no codigo.
 * Veja fiscal.ArquivoEmitente (ordem de busca) e a tela
 * Cadastros > Configuracao Fiscal do Emitente.
 * Dados do emitente em branco no arquivo sao completados pela tabela "empresa".
 */
public final class ConfigFiscal {

    /** Caminho do arquivo em uso (definido ao carregar; veja ArquivoEmitente). */
    public static String ARQUIVO = ArquivoEmitente.NOME_ARQUIVO;

    public static String CNPJ_EMITENTE = "";
    public static String AMBIENTE = "2";          // 1 = producao, 2 = homologacao
    /** Regime tributario: 1 = Simples Nacional, 2 = Simples (excesso de sublimite), 3 = Regime Normal. */
    public static String CRT = "1";
    public static String IM = "";
    /** Codigo IBGE do municipio do emitente (7 digitos). Vazio = procura pelo nome (MUNICIPIO/UF). */
    public static String COD_MUNICIPIO = "";
    /** Codigo IBGE da UF do emitente (SP = 35). */
    public static String CODIGO_UF = "";
    public static String FONE_EMITENTE = "";
    /** Certificado A1 (.pfx) usado para assinar e transmitir para a SEFAZ. */
    public static String CERT_PATH = "";
    public static String CERT_PASSWORD = "";
    /** Origem da mercadoria (0 = nacional). */
    public static String ORIGEM = "0";
    /** Aliquota de ICMS usada somente com CST 00 (Regime Normal). */
    public static java.math.BigDecimal ALIQ_ICMS = new java.math.BigDecimal("18");
    /** Versao do QR Code da NFC-e: 3 (sem CSC, NT 2025.001) ou 2 (com CSC). */
    public static String QRCODE_VERSAO = "3";
    /** Responsavel tecnico (grupo infRespTec): so vai no XML se o CNPJ estiver preenchido. */
    public static String RESP_TEC_CNPJ = "";
    public static String RESP_TEC_CONTATO = "";
    public static String RESP_TEC_EMAIL = "";
    public static String RESP_TEC_FONE = "";
    public static int SERIE = 1;
    public static String CFOP_PADRAO = "5102";    // usado quando o produto nao tem CFOP
    public static String CST_ICMS = "102";        // CSOSN/CST para CFOP 5102
    public static String CST_ICMS_ST = "500";     // CSOSN/CST para CFOP 5405
    public static String CEST_PADRAO = "";        // obrigatorio quando CFOP = 5405

    /**
     * Seleciona no combo de CFOP da tela a opcao do CFOP padrao do emitente (chave CFOP do
     * emitente.properties). Ex.: empresa que vende tudo com ST (5405) ja abre em 5405.
     */
    public static void selecionarCfopPadrao(javax.swing.JComboBox<String> combo) {
        try {
            carregar();
            String alvo = somenteNumeros(CFOP_PADRAO);
            for (int i = 0; i < combo.getItemCount(); i++) {
                if (String.valueOf(combo.getItemAt(i)).startsWith(alvo)) { combo.setSelectedIndex(i); return; }
            }
        } catch (Throwable ignored) { }
    }
    public static String PIS_CST = "07";
    public static String COFINS_CST = "07";
    public static String LOJA = "";               // codigo da loja na tabela produtos (vazio = qualquer)
    public static String PASTA_NFCE = "C:/nfce";  // onde ficam logs e PDFs
    /** Copia organizada dos XMLs: PASTA_XML_MENSAL/CNPJ/ANO/MES (ver XmlMensal). Padrao C:/nf. */
    public static String PASTA_XML_MENSAL = "C:/nf";
    /** 1.9.9: pasta FISCAL no servidor (CNPJ/ANO/MES/NF-E|NFCE), informada na Configuração do Emitente. Vazio = só local. */
    public static String PASTA_FISCAL = "";
    /** 1.9.9: pasta FISCAL local, usada quando o servidor não está acessível. Padrão C:/FISCAL. */
    public static String PASTA_FISCAL_LOCAL = "C:/FISCAL";

    /** Valor escrito no emitente.properties (pode estar vazio ou relativo). */
    public static String PASTA_NFCE_INFORMADA = "C:/nfce";

    /**
     * PASTA_NFCE sempre absoluta. Vazia -> C:/nfce. Relativa -> a partir da pasta do sistema (onde esta o .jar).
     * Antes, vazia/relativa gravava XML e DANFE na pasta de onde o sistema foi ABERTO (atalho, IDE, jar...),
     * espalhando os arquivos por varias pastas.
     */
    public static String pastaAbsoluta(String valor) {
        String v = valor == null ? "" : valor.trim().replace('\\', '/');
        if (v.isEmpty()) v = "C:/nfce";
        java.io.File f = new java.io.File(v);
        if (!f.isAbsolute()) {
            java.io.File base = ArquivoEmitente.pastaDoSistema();
            if (base != null) f = new java.io.File(base, v);
        }
        return f.getAbsolutePath().replace('\\', '/');
    }
    /** Logo do emitente no DANFE da NF-e (PNG/JPG). Vazio = C:/certificados/logo.png se existir. */
    public static String LOGO_DANFE = "";
    public static String TERMINAL = "";           // IP deste caixa (o mesmo de pre_vendas.IP_TERMINAL)
    /**
     * ESCPOS   = imprime direto na termica (Epson), montando o cupom com comandos ESC/POS (recomendado)
     * IMPRIMIR = manda o PDF do DANFCE (gerado pelo sistema) para a impressora padrao
     * ABRIR    = so abre o PDF na tela
     */
    public static String IMPRESSAO_NFCE = "ABRIR";
    /** Nome (ou parte do nome) da impressora no Windows, ex.: TM-T20. Vazio = impressora padrao. */
    public static String IMPRESSORA_NFCE = "";
    /** Colunas por linha no cupom (80 mm, fonte normal: 48; algumas impressoras: 42). */
    public static int COLUNAS_CUPOM = 48;
    /** Minutos em que uma venda igual (cliente, caixa, total e itens) e considerada ja emitida. */
    public static int JANELA_DUPLICIDADE_MIN = 30;
    /** NF-e (DANFE A4): ABRIR = abre o PDF | IMPRIMIR = manda o PDF para a impressora padrao. */
    public static String IMPRESSAO_NFE = "ABRIR";
    /** Serie da NF-e (modelo 55). */
    public static int SERIE_NFE = 1;
    /** Modalidade de frete da NF-e: 9 = sem transporte, 0 = por conta do emitente, 1 = do destinatario. */
    public static int MODALIDADE_FRETE_NFE = 9;
    /** Numero do caixa gravado em notas_fiscais.num_caixa. */
    public static int NUM_CAIXA = 1;

    // Dados do emitente para o cabecalho do cupom (ja existem no emitente.properties)
    public static String NOME_EMITENTE = "";
    public static String IE_EMITENTE = "";
    public static String ENDERECO = "";
    public static String NRO = "";
    public static String BAIRRO = "";
    public static String MUNICIPIO = "";
    public static String UF = "SP";
    public static String CEP = "";
    // CSC (somente para o QR Code versao 2 da NFC-e)
    public static String CSC_ID = "";
    public static String CSC = "";

    private static boolean carregado = false;

    private ConfigFiscal() { }

    public static synchronized void carregar() {
        if (carregado) return;
        java.io.File arquivo = ArquivoEmitente.localizar();
        ARQUIVO = arquivo != null ? arquivo.getPath() : ArquivoEmitente.destinoGravacao().getPath();
        Properties p = ArquivoEmitente.ler(); // erro com instrucoes se o cliente ainda nao configurou
        CNPJ_EMITENTE = somenteNumeros(p.getProperty("CNPJ_EMITENTE", ""));
        CRT = somenteNumeros(p.getProperty("CRT", "1"));
        if (CRT.isEmpty()) CRT = "1";
        IM = p.getProperty("IM", "").trim();
        COD_MUNICIPIO = somenteNumeros(p.getProperty("COD_MUNICIPIO", ""));
        CODIGO_UF = somenteNumeros(p.getProperty("CODIGO_UF", ""));
        FONE_EMITENTE = somenteNumeros(p.getProperty("FONE", ""));
        CERT_PATH = p.getProperty("CERT_PATH", "").trim().replace('\\', '/');
        CERT_PASSWORD = p.getProperty("CERT_PASSWORD", "");
        ORIGEM = somenteNumeros(p.getProperty("ORIGEM", "0"));
        if (ORIGEM.isEmpty()) ORIGEM = "0";
        try {
            ALIQ_ICMS = new java.math.BigDecimal(p.getProperty("ALIQ_ICMS", "18").trim().replace(',', '.'));
        } catch (Exception e) {
            ALIQ_ICMS = new java.math.BigDecimal("18");
        }
        QRCODE_VERSAO = somenteNumeros(p.getProperty("QRCODE_VERSAO", "3"));
        if (!"2".equals(QRCODE_VERSAO)) QRCODE_VERSAO = "3";
        RESP_TEC_CNPJ = somenteNumeros(p.getProperty("RESP_TEC_CNPJ", ""));
        RESP_TEC_CONTATO = p.getProperty("RESP_TEC_CONTATO", "").trim();
        RESP_TEC_EMAIL = p.getProperty("RESP_TEC_EMAIL", "").trim();
        RESP_TEC_FONE = somenteNumeros(p.getProperty("RESP_TEC_FONE", ""));
        AMBIENTE = p.getProperty("AMBIENTE", "2").trim();
        SERIE = Integer.parseInt(p.getProperty("SERIE_NFCE", p.getProperty("SERIE", "1")).trim());
        CFOP_PADRAO = p.getProperty("CFOP", "5102").trim();
        CST_ICMS = p.getProperty("CST", "102").trim();
        CST_ICMS_ST = p.getProperty("CST_ST", "500").trim();
        // linha vazia no arquivo (CST= / CST_ST=) = padrao do regime: Simples 102/500, Normal 00/60
        boolean regimeNormal = "3".equals(CRT);
        if (CST_ICMS.isEmpty()) CST_ICMS = regimeNormal ? "00" : "102";
        if (CST_ICMS_ST.isEmpty()) CST_ICMS_ST = regimeNormal ? "60" : "500";
        CEST_PADRAO = somenteNumeros(p.getProperty("CEST", ""));
        PIS_CST = p.getProperty("PIS_CST", "07").trim();
        COFINS_CST = p.getProperty("COFINS_CST", "07").trim();
        LOJA = p.getProperty("LOJA", "").trim();
        PASTA_NFCE_INFORMADA = p.getProperty("PASTA_NFCE", "C:/nfce").trim();
        PASTA_NFCE = pastaAbsoluta(PASTA_NFCE_INFORMADA);
        String mensal = p.getProperty("PASTA_XML_MENSAL", "C:/nf").trim();
        PASTA_XML_MENSAL = pastaAbsoluta(mensal.isEmpty() ? "C:/nf" : mensal);
        String fs = p.getProperty("PASTA_FISCAL", "").trim();
        PASTA_FISCAL = fs.replace('\\', '/');
        String fl = p.getProperty("PASTA_FISCAL_LOCAL", "").trim();
        PASTA_FISCAL_LOCAL = fl.isEmpty() ? "C:/FISCAL" : fl.replace('\\', '/');
        LOGO_DANFE = p.getProperty("LOGO_DANFE", "C:/certificados/logo.png").trim().replace('\\', '/');
        TERMINAL = p.getProperty("TERMINAL", "").trim();
        IMPRESSAO_NFCE = p.getProperty("IMPRESSAO_NFCE", "ABRIR").trim().toUpperCase();
        IMPRESSORA_NFCE = p.getProperty("IMPRESSORA_NFCE", "").trim();
        try { COLUNAS_CUPOM = Integer.parseInt(p.getProperty("COLUNAS_CUPOM", "48").trim()); } catch (Exception e) { COLUNAS_CUPOM = 48; }
        IMPRESSAO_NFE = p.getProperty("IMPRESSAO_NFE", "ABRIR").trim().toUpperCase();
        try { SERIE_NFE = Integer.parseInt(p.getProperty("SERIE_NFE", "1").trim()); } catch (Exception e) { SERIE_NFE = 1; }
        try { MODALIDADE_FRETE_NFE = Integer.parseInt(p.getProperty("MODALIDADE_FRETE_NFE", "9").trim()); } catch (Exception e) { MODALIDADE_FRETE_NFE = 9; }
        try { NUM_CAIXA = Integer.parseInt(p.getProperty("NUM_CAIXA", "1").trim()); } catch (Exception e) { NUM_CAIXA = 1; }
        try { JANELA_DUPLICIDADE_MIN = Integer.parseInt(p.getProperty("JANELA_DUPLICIDADE_MIN", "30").trim()); } catch (Exception e) { JANELA_DUPLICIDADE_MIN = 30; }
        NOME_EMITENTE = p.getProperty("NOME_EMITENTE", "").trim();
        IE_EMITENTE = p.getProperty("IE_EMITENTE", "").trim();
        ENDERECO = p.getProperty("ENDERECO", "").trim();
        NRO = p.getProperty("NRO", "").trim();
        BAIRRO = p.getProperty("BAIRRO", "").trim();
        MUNICIPIO = p.getProperty("MUNICIPIO", "").trim();
        UF = p.getProperty("UF", "").trim();
        CEP = p.getProperty("CEP", "").trim();
        CSC_ID = p.getProperty("CSC_ID", "").trim();
        CSC = p.getProperty("CSC", "").trim();

        completarPelaEmpresaDoEmitente(p);
        completarPelaTabelaEmpresa();
        if (UF.isEmpty()) UF = "SP";

        if (CNPJ_EMITENTE.length() != 14) throw new IllegalStateException("CNPJ_EMITENTE invalido em " + ARQUIVO);
        if (CODIGO_UF.isEmpty()) CODIGO_UF = fiscal.sefaz.WebServicesSefaz.codigoUf(UF);
        conferirCnpjComEmpresa();
        carregado = true;
    }

    /** Forca uma nova leitura (usado depois de salvar a tela de configuracao). */
    public static synchronized void recarregar() {
        carregado = false;
        carregar();
    }

    /**
     * Seguranca "cada cliente tem o seu": o CNPJ do arquivo precisa ser de uma empresa cadastrada
     * na tabela empresa DESTE banco. Se nao for, o arquivo e de outro cliente e a emissao e bloqueada.
     * (Tabela empresa vazia ou banco indisponivel: nao bloqueia.)
     */
    private static void conferirCnpjComEmpresa() {
        java.util.List<String> cnpjs = new java.util.ArrayList<>();
        try (java.sql.Connection c = util.Conexao.getConexao();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT cnpj FROM empresa");
             java.sql.ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String d = somenteNumeros(rs.getString(1));
                if (d.length() == 14) cnpjs.add(d);
            }
        } catch (Throwable t) {
            System.err.println("[ConfigFiscal] Nao foi possivel conferir o CNPJ com a tabela empresa: " + t.getMessage());
            return;
        }
        if (cnpjs.isEmpty() || cnpjs.contains(CNPJ_EMITENTE)) return;
        throw new IllegalStateException("O arquivo do emitente em uso e de OUTRO CNPJ:\n"
                + "  Arquivo: " + ARQUIVO + "\n"
                + "  CNPJ do arquivo: " + CNPJ_EMITENTE + "\n"
                + "  CNPJ(s) cadastrado(s) na tabela empresa: " + String.join(", ", cnpjs) + "\n"
                + "Emissao bloqueada para nao emitir nota com a chave de outro cliente.\n"
                + "Corrija em Cadastros > Configuracao Fiscal do Emitente (ou troque o arquivo).");
    }

    /**
     * 1.12.0: o cadastro de Empresas e a fonte dos dados do emitente (a tela Empresas grava o arquivo ao salvar).
     * Aqui, o que ficou em branco no arquivo vem da linha da empresa do MESMO CNPJ (e filial FILIAL_EMITENTE):
     * IE, IM, CRT, endereco, municipio, codigo IBGE, CEP, telefone e o certificado da filial.
     */
    private static void completarPelaEmpresaDoEmitente(Properties p) {
        if (CNPJ_EMITENTE.length() != 14) return;
        String filial = p.getProperty("FILIAL_EMITENTE", "").trim();
        String sql = "SELECT * FROM empresa WHERE REPLACE(REPLACE(REPLACE(cnpj,'.',''),'/',''),'-','') = ? "
                + "ORDER BY (COALESCE(codigo_filial,'') = ?) DESC, id LIMIT 1";
        try (java.sql.Connection c = util.Conexao.getConexao()) {
            visao.ManutencaoEmpresa.garantirColunas(c);
            try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, CNPJ_EMITENTE);
                ps.setString(2, filial);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return;
                    String[] end = EmpresaCertificado.separarEndereco(col(rs, "logradouro"), col(rs, "endereco"));
                    if (NOME_EMITENTE.isEmpty()) NOME_EMITENTE = col(rs, "razao_social");
                    if (IE_EMITENTE.isEmpty()) IE_EMITENTE = col(rs, "inscricao_estadual").replaceAll("[.\\-/]", "");
                    if (IM.isEmpty()) IM = col(rs, "inscricao_municipal");
                    if (somenteNumeros(p.getProperty("CRT", "")).isEmpty() && !somenteNumeros(col(rs, "crt")).isEmpty())
                        CRT = somenteNumeros(col(rs, "crt"));
                    if (ENDERECO.isEmpty()) ENDERECO = end[0];
                    // 1.22.2: arquivo com S/N (gravado quando a ficha nao tinha numero) cede ao numero da ficha
                    if (NRO.isEmpty() || (NRO.equalsIgnoreCase("S/N") && !end[1].isEmpty())) NRO = end[1];
                    if (BAIRRO.isEmpty()) BAIRRO = col(rs, "bairro");
                    if (MUNICIPIO.isEmpty()) MUNICIPIO = col(rs, "cidade");
                    if (COD_MUNICIPIO.isEmpty()) COD_MUNICIPIO = somenteNumeros(col(rs, "cod_municipio"));
                    if (UF.isEmpty()) UF = col(rs, "uf").toUpperCase();
                    if (CEP.isEmpty()) CEP = somenteNumeros(col(rs, "cep"));
                    if (FONE_EMITENTE.isEmpty()) FONE_EMITENTE = somenteNumeros(col(rs, "telefone"));
                    String cert = col(rs, "cert_arquivo").replace('\\', '/');
                    if ((CERT_PATH.isEmpty() || !new java.io.File(CERT_PATH).isFile()) && !cert.isEmpty() && new java.io.File(cert).isFile()) {
                        CERT_PATH = cert;
                        String s = col(rs, "cert_senha");
                        if (s.startsWith("B64:")) {
                            try { s = new String(java.util.Base64.getDecoder().decode(s.substring(4)), StandardCharsets.UTF_8); }
                            catch (IllegalArgumentException ignored) { }
                        }
                        CERT_PASSWORD = s;
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[ConfigFiscal] Empresa do emitente indisponivel: " + t.getMessage());
        }
    }

    private static String col(java.sql.ResultSet rs, String nome) {
        try {
            String v = rs.getString(nome);
            return v == null ? "" : v.trim();
        } catch (java.sql.SQLException e) {
            return "";
        }
    }

    /** Dados do emitente que ficaram em branco no arquivo vem da tabela empresa (primeira cadastrada). */
    private static void completarPelaTabelaEmpresa() {
        if (!CNPJ_EMITENTE.isEmpty() && !NOME_EMITENTE.isEmpty() && !IE_EMITENTE.isEmpty()
                && !ENDERECO.isEmpty() && !BAIRRO.isEmpty() && !CEP.isEmpty() && !UF.isEmpty()) return;
        try {
            visao.EmpresaModel e = new visao.EmpresaDAO().buscarEmpresaMatriz();
            if (e == null) return;
            if (CNPJ_EMITENTE.isEmpty()) CNPJ_EMITENTE = somenteNumeros(e.getCnpj());
            if (NOME_EMITENTE.isEmpty()) NOME_EMITENTE = e.getRazaoSocial().trim();
            if (IE_EMITENTE.isEmpty()) IE_EMITENTE = e.getIe().trim();
            if (ENDERECO.isEmpty()) ENDERECO = e.getLogradouro().trim();
            if (BAIRRO.isEmpty()) BAIRRO = e.getBairro().trim();
            if (CEP.isEmpty()) CEP = somenteNumeros(e.getCep());
            if (e.getUf() != null && !e.getUf().trim().isEmpty() && UF.isEmpty()) UF = e.getUf().trim();
        } catch (Throwable t) {
            System.err.println("[ConfigFiscal] Tabela empresa indisponivel: " + t.getMessage());
        }
    }

    /** IP do terminal configurado no emitente.properties (vazio se nao houver ou se o arquivo nao abrir). */
    public static String terminalConfigurado() {
        try {
            carregar();
            return TERMINAL;
        } catch (Exception e) {
            return "";
        }
    }

    public static String somenteNumeros(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }
}
