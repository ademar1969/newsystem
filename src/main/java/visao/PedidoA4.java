package visao;

import util.Conexao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * PEDIDO A4 / ORDEM DE ENTREGA em PDF (modelo profissional, sem valor fiscal).
 *
 *  - Dados da empresa (tabela empresa), do cliente e endereço de entrega (tabela cadastro)
 *  - Itens do pedido (vendas / itens_venda)
 *  - Equipamentos em COMODATO da venda, com a data de retorno
 *  - Termo: o equipamento deve retornar ao local de origem em perfeitas condições,
 *    com as peças adicionais
 *  - Campos de assinatura (entregue por / recebido por) e código de barras do pedido
 *
 * Uso:
 *     PedidoA4.emitir(this, idVenda, usuario);   // pergunta a data de retorno e abre o PDF
 *     PedidoA4.emitirPerguntandoPedido(this, usuario); // pede o número do pedido antes
 */
public class PedidoA4 {

    // ------------------------------------------------------------------ aparência
    private static final float M = 36f;                                  // margem
    private static final float W = PdfSimples.A4_LARGURA - 2 * M;         // largura útil
    private static final float RODAPE = 40f;

    private static final float[] AZUL_ESCURO = PdfSimples.rgb(10, 42, 74);
    private static final float[] AZUL = PdfSimples.rgb(24, 76, 120);
    private static final float[] FUNDO = PdfSimples.rgb(242, 245, 249);
    private static final float[] ZEBRA = PdfSimples.rgb(248, 250, 252);
    private static final float[] BORDA = PdfSimples.rgb(200, 208, 218);
    private static final float[] TEXTO = PdfSimples.rgb(30, 38, 50);
    private static final float[] SUAVE = PdfSimples.rgb(100, 112, 128);
    private static final float[] BRANCO = PdfSimples.rgb(255, 255, 255);
    private static final float[] LARANJA = PdfSimples.rgb(214, 96, 20);
    private static final float[] LARANJA_FUNDO = PdfSimples.rgb(253, 243, 234);

    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final SimpleDateFormat DATA_HORA = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final NumberFormat MOEDA = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    private static final NumberFormat QTD = NumberFormat.getNumberInstance(new Locale("pt", "BR"));

    static {
        QTD.setMaximumFractionDigits(3);
        QTD.setMinimumFractionDigits(0);
    }

    /** Pasta onde os PDFs são gravados. */
    public static File pastaPdf() {
        File docs = new File(System.getProperty("user.home"), "Documents");
        return new File(docs.isDirectory() ? docs : new File(System.getProperty("user.home")), "PedidosA4");
    }

    // =========================================================================
    // DADOS
    // =========================================================================
    public static class Empresa {
        String fantasia = "", razao = "", cnpj = "", ie = "", endereco = "", bairro = "", cidade = "", uf = "",
                cep = "", telefone = "", email = "";
    }

    public static class Cliente {
        String id = "", nome = "", doc = "", ieRg = "", telefone = "", email = "", endereco = "", bairro = "",
                cidade = "", uf = "", cep = "";

        String enderecoCompleto() {
            StringBuilder sb = new StringBuilder(endereco);
            if (!bairro.isEmpty()) sb.append(sb.length() > 0 ? " - " : "").append(bairro);
            String cid = cidade + (uf.isEmpty() ? "" : (cidade.isEmpty() ? "" : "/") + uf);
            if (!cid.isEmpty()) sb.append(sb.length() > 0 ? " - " : "").append(cid);
            if (!cep.isEmpty()) sb.append(sb.length() > 0 ? " - CEP " : "CEP ").append(cep);
            return sb.toString();
        }
    }

    public static class Item {
        int numero;
        String codigo = "", descricao = "", unidade = "UN";
        /** Codigo impresso: produtos.codigo_produto (sem ele, o codigo gravado na venda). codigo = controle (uso interno). */
        String codigoImpresso = "";
        double quantidade, unitario, total;
        boolean comodato;
        List<String> unidades = new ArrayList<>();
    }

    public static class Equipamento {
        String descricao = "", identificacao = "";
        Timestamp saida;
        /** 1.10.0: o que vai junto (ficha / kit + codigos lidos) e a retirada marcada. */
        String acompanha = "";
        java.sql.Date retirada;
    }

    public static class Pedido {
        long numero;
        Timestamp data;
        String formaPagamento = "", vendedor = "";
        double total;
        Empresa empresa = new Empresa();
        Cliente cliente = new Cliente();
        List<Item> itens = new ArrayList<>();
        List<Equipamento> equipamentos = new ArrayList<>();
        // informados na emissão
        Date dataRetorno;
        String enderecoEntrega = "";
        /** 1.31.1: vem preenchida com a observacao da nota (informacoes complementares) do pedido, se houver. */
        public String observacoes = "";
        /** 1.31.1: quadro ENTREGA / RETIRADA (null = linha para preencher a mao). */
        public Date dataEntrega, dataRetirada;
        String emitidoPor = "";
    }

    /** Carrega tudo o que o documento precisa. */
    public static Pedido carregar(long idVenda) throws Exception {
        // garante que as chopeiras vendidas já estejam ligadas à venda
        try { new estoque.VendaEquipamentoSync("PEDIDO_A4").sincronizar(); } catch (Exception ignored) {}

        Pedido p = new Pedido();
        p.numero = idVenda;
        try (Connection c = Conexao.getConexao()) {
            // ---- venda
            String pk = chavePrimaria(c, "vendas", "id", "id_venda");
            String idCliente = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM vendas WHERE " + pk + " = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new Exception("Pedido " + idVenda + " não encontrado.");
                    Set<String> cols = colunas(rs);
                    if (cols.contains("status") && texto(rs, cols, "status").toUpperCase().contains("CANCEL")) {
                        throw new Exception("O pedido " + idVenda + " está CANCELADO. Não é possível emitir a Ordem de Entrega.");
                    }
                    idCliente = texto(rs, cols, "id_cliente", "cod_cliente");
                    p.cliente.nome = texto(rs, cols, "nome_cliente");
                    p.formaPagamento = texto(rs, cols, "forma_pagamento");
                    p.vendedor = texto(rs, cols, "usuario", "vendedor", "operador");
                    p.total = numero(rs, cols, "valor_total", "total");
                    if (cols.contains("data_venda")) p.data = util.DataBanco.ler(rs, "data_venda");
                }
            }
            if (p.data == null) p.data = new Timestamp(System.currentTimeMillis());

            // ---- empresa
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM empresa LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Set<String> cols = colunas(rs);
                    Empresa e = p.empresa;
                    e.fantasia = texto(rs, cols, "nome_fantasia", "fantasia", "nome");
                    e.razao = texto(rs, cols, "razao_social", "razao");
                    e.cnpj = formatarDoc(texto(rs, cols, "cnpj"));
                    e.ie = texto(rs, cols, "ie", "inscricao_estadual", "insc_estadual");
                    String rua = texto(rs, cols, "logradouro", "rua");
                    String num = texto(rs, cols, "numero", "endereco_numero");
                    String end = texto(rs, cols, "endereco");
                    e.endereco = orcamento.OrcamentoPdf.montarEndereco(rua, num, end);
                    e.bairro = texto(rs, cols, "bairro");
                    e.cidade = texto(rs, cols, "cidade", "municipio");
                    e.uf = texto(rs, cols, "uf", "estado");
                    e.cep = formatarCep(texto(rs, cols, "cep"));
                    e.telefone = texto(rs, cols, "telefone", "fone", "celular");
                    e.email = texto(rs, cols, "email", "e_mail");
                }
            } catch (SQLException e) {
                System.err.println("[Pedido A4] Empresa não carregada: " + e.getMessage());
            }

            // ---- cliente
            p.cliente.id = idCliente == null ? "" : idCliente;
            if (idCliente != null) {
                try (PreparedStatement ps = c.prepareStatement("SELECT * FROM cadastro WHERE id = ? LIMIT 1")) {
                    ps.setString(1, idCliente);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            Set<String> cols = colunas(rs);
                            Cliente cl = p.cliente;
                            String nome = texto(rs, cols, "nome", "razao_social", "nome_cliente");
                            if (!nome.isEmpty()) cl.nome = nome;
                            cl.doc = formatarDoc(texto(rs, cols, "cpf_cnpj", "cnpj_cpf", "cpf", "cnpj", "documento"));
                            cl.ieRg = texto(rs, cols, "rg_ie", "ie_rg", "rg", "ie", "inscricao_estadual");
                            cl.telefone = juntar(" / ", texto(rs, cols, "telefone", "fone"), texto(rs, cols, "celular"));
                            cl.email = texto(rs, cols, "email", "e_mail");
                            String rua = texto(rs, cols, "logradouro", "endereco", "rua");
                            String num = texto(rs, cols, "numero");
                            String comp = texto(rs, cols, "complemento");
                            cl.endereco = juntar(" - ", juntar(", ", rua, num), comp);
                            cl.bairro = texto(rs, cols, "bairro");
                            cl.cidade = texto(rs, cols, "cidade", "municipio");
                            cl.uf = texto(rs, cols, "estado", "uf");
                            cl.cep = formatarCep(texto(rs, cols, "cep"));
                        }
                    }
                } catch (SQLException e) {
                    System.err.println("[Pedido A4] Cliente não carregado: " + e.getMessage());
                }
            }
            p.enderecoEntrega = p.cliente.enderecoCompleto();

            // ---- produtos controlados (comodato)
            Set<String> controlados = new HashSet<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT controle FROM produto_complemento WHERE controla_unidades = 1");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) controlados.add(rs.getString(1));
            } catch (SQLException ignored) { }

            // ---- unidades (chopeiras) ligadas a esta venda
            Map<String, List<String>> unidadesPorProduto = new HashMap<>();
            java.math.BigDecimal litrosVenda = null;
            try { estoque.TabelasEstoque.garantir(c); } catch (Exception ignored) { }
            estoque.EquipamentoRepository.aplicarAgendaDaVenda(c, idVenda); // 1.10.0: kit / datas da venda nas chopeiras
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT u.controle, u.identificacao, u.data_saida, COALESCE(NULLIF(u.acompanha, ''), "
                            + "(SELECT a.obs_kit FROM equipamento_agenda_venda a WHERE a.venda_id = vi.venda_id AND a.controle = vi.controle)) AS acompanha, "
                            + "u.data_retirada, " + estoque.EquipamentoRepository.SQL_DESCRICAO + " AS descricao FROM equipamento_venda_item vi " +
                            "JOIN equipamento_unidade u ON u.id = vi.unidade_id " +
                            "LEFT JOIN produtos p ON p.controle = u.controle " +
                            "WHERE vi.venda_id = ? ORDER BY p.descricao, u.identificacao")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Equipamento eq = new Equipamento();
                        eq.descricao = nvl(rs.getString("descricao"));
                        eq.identificacao = nvl(rs.getString("identificacao"));
                        eq.saida = rs.getTimestamp("data_saida");
                        eq.acompanha = nvl(rs.getString("acompanha"));
                        if (eq.acompanha.isEmpty()) { // venda sem o texto guardado: monta pela ficha com os litros desta venda
                            try {
                                if (litrosVenda == null) litrosVenda = estoque.KitEquipamentoRepository.litrosDaVenda(c, idVenda);
                                eq.acompanha = estoque.KitEquipamentoRepository.textoAcompanha(c, rs.getInt("controle"), litrosVenda);
                            } catch (Exception ignored) { }
                        }
                        eq.retirada = rs.getDate("data_retirada");
                        p.equipamentos.add(eq);
                        unidadesPorProduto.computeIfAbsent(rs.getString("controle"), k -> new ArrayList<>())
                                .add(eq.identificacao);
                    }
                }
            } catch (SQLException e) {
                System.err.println("[Pedido A4] Equipamentos não carregados: " + e.getMessage());
            }

            // ---- itens
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT i.*, p.descricao AS desc_prod, p.unidade AS un_prod, p.codigo_produto AS cod_cadastro FROM itens_venda i " +
                            "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) " +
                            "WHERE i.venda_id = ? ORDER BY 1")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    Set<String> cols = colunas(rs);
                    int n = 1;
                    while (rs.next()) {
                        Item it = new Item();
                        it.numero = n++;
                        it.codigo = texto(rs, cols, "codigo_produto");
                        String codCad = texto(rs, cols, "cod_cadastro");
                        it.codigoImpresso = !codCad.isEmpty() && !"0".equals(codCad) ? codCad : it.codigo;
                        it.descricao = texto(rs, cols, "desc_prod", "descricao");
                        // 1.31.4: item sem valor (F9) sai com o tipo na linha do produto
                        String tipo = fiscal.ItemEspecial.normalizar(texto(rs, cols, "tipo_item"));
                        if (!tipo.isEmpty()) {
                            String fat = texto(rs, cols, "faturado_pedidos");
                            double dev = numero(rs, cols, "devolvido_qtd");
                            it.descricao = it.descricao + " *** " + tipo + " (SEM VALOR)"
                                    + (fat.isEmpty() ? "" : " - FATURADO NO PEDIDO " + fat)
                                    + (dev > 0 ? " - DEVOLVIDO " + FaturarItensSemValor.fmtQtd(dev) : "") + " ***";
                        }
                        String un = texto(rs, cols, "un_prod", "unidade");
                        it.unidade = un.isEmpty() ? "UN" : un.toUpperCase();
                        it.quantidade = numero(rs, cols, "quantidade", "qtd");
                        it.unitario = numero(rs, cols, "valor_unitario", "preco_unitario");
                        it.total = numero(rs, cols, "valor_total", "total");
                        it.comodato = controlados.contains(it.codigo) || unidadesPorProduto.containsKey(it.codigo);
                        if (unidadesPorProduto.containsKey(it.codigo)) it.unidades.addAll(unidadesPorProduto.get(it.codigo));
                        p.itens.add(it);
                    }
                }
            }
            if (p.total <= 0) for (Item it : p.itens) p.total += it.total;
            p.observacoes = observacaoDaNota(c, idVenda);
            // 1.31.1: endereco, datas e observacoes gravados no "Entregar" (tela Emitir Documento)
            EntregaPedido.aplicar(p, EntregaPedido.carregar(c, idVenda));
            // 1.34.0: sempre o numero do lote de fabricacao (Manufatura); com nota emitida ja vem no texto da nota
            if (!p.observacoes.toUpperCase().contains(manufatura.LotesVenda.MARCA)) {
                java.util.Map<Integer, Double> qtdLote = manufatura.LotesVenda.mapa();
                for (Item it : p.itens) {
                    try {
                        manufatura.LotesVenda.somar(qtdLote, Integer.parseInt(it.codigo.trim()), it.quantidade);
                    } catch (NumberFormatException semControle) { /* item sem produto cadastrado */ }
                }
                String lotes = manufatura.LotesVenda.texto(c, qtdLote);
                if (!lotes.isEmpty()) p.observacoes = p.observacoes.isEmpty() ? lotes : p.observacoes + "\n" + lotes;
            }
        }
        return p;
    }

    /**
     * 1.31.1: observacao da nota do pedido: informacoes complementares (infCpl) do XML da NF-e / NFC-e, sem os textos
     * automaticos (Simples Nacional, tributos aproximados, homologacao); sem XML, a observacao digitada no app.
     */
    public static String observacaoDaNota(Connection c, long idVenda) {
        java.util.LinkedHashSet<String> chaves = new java.util.LinkedHashSet<>();
        String obsApp = "";
        try (PreparedStatement ps = c.prepareStatement("SELECT CHAVE, OBSERVACAO FROM app_venda WHERE ID_VENDA = ? ORDER BY ID DESC")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!nvl(rs.getString(1)).isEmpty()) chaves.add(nvl(rs.getString(1)));
                    if (obsApp.isEmpty()) obsApp = nvl(rs.getString(2));
                }
            }
        } catch (SQLException semApp) { /* base sem o app de vendas */ }
        try (PreparedStatement ps = c.prepareStatement("SELECT chave FROM venda_documento_fiscal WHERE venda_id = ? ORDER BY 1 DESC")) {
            ps.setLong(1, idVenda);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) if (!nvl(rs.getString(1)).isEmpty()) chaves.add(nvl(rs.getString(1)));
            }
        } catch (SQLException semTabela) { /* base antiga */ }
        String infCpl = "";
        for (String ch : chaves) {
            if (ch.length() != 44) continue;
            File xml = email.EnvioEmail.xmlFiscal(ch, "65".equals(ch.substring(20, 22)) ? "nfce" : "nfe");
            if (xml == null) continue;
            try {
                String x = new String(java.nio.file.Files.readAllBytes(xml.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("<infCpl>(.*?)</infCpl>", java.util.regex.Pattern.DOTALL).matcher(x);
                if (m.find()) { infCpl = limparInfCpl(m.group(1)); break; }
            } catch (Exception ignorado) { }
        }
        if (obsApp.isEmpty()) return infCpl;
        if (infCpl.toUpperCase().contains(obsApp.toUpperCase())) return infCpl;
        return infCpl.isEmpty() ? obsApp : obsApp + "\n" + infCpl;
    }

    private static String limparInfCpl(String s) {
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
        StringBuilder out = new StringBuilder();
        for (String parte : s.split("\\s*\\|\\s*")) {
            String u = parte.toUpperCase();
            if (parte.trim().isEmpty() || u.contains("SIMPLES NACIONAL") || u.contains("12.741") || u.contains("APROX")
                    || u.contains("HOMOLOGA") || u.contains("SEM VALOR FISCAL")
                    || u.contains(fiscal.ItemEspecial.MARCA_OBS)) continue;   // 1.31.4: ja esta na linha do item
            if (out.length() > 0) out.append(" | ");
            out.append(parte.trim());
        }
        return out.toString();
    }

    // =========================================================================
    // LAYOUT DO PDF
    // =========================================================================
    private final PdfSimples pdf = new PdfSimples();
    private final Pedido p;
    private float y;

    private PedidoA4(Pedido p) {
        this.p = p;
    }

    public static File gerarPdf(Pedido p, File arquivo) throws Exception {
        PedidoA4 doc = new PedidoA4(p);
        doc.montar();
        doc.pdf.salvar(arquivo);
        return arquivo;
    }

    private void montar() {
        cabecalho(true);
        blocoCliente();
        blocoEntrega();
        blocoItens();
        blocoTotais();
        blocoPix();
        if (!p.equipamentos.isEmpty() || temItemComodato()) {
            blocoEquipamentos();
            blocoTermo();
        }
        blocoObservacoes();
        blocoAssinaturas();
        rodapes();
    }

    /** 1.28.0: PIX em letra grande com QR Code (Cadastro da Empresa > dados dos documentos). */
    private void blocoPix() {
        DadosDocumento dd = DadosDocumento.atual();
        if (!dd.temPix()) return;
        garantir(132);
        float h = dd.desenharPix(pdf, M, y, W, java.math.BigDecimal.valueOf(p.total).setScale(2, java.math.RoundingMode.HALF_UP),
                "PED" + p.numero, FUNDO, AZUL, AZUL_ESCURO, TEXTO, SUAVE);
        y += h + 12;
    }

    private boolean temItemComodato() {
        for (Item it : p.itens) if (it.comodato) return true;
        return false;
    }

    /** Se não couber, vai para a próxima página (com cabeçalho resumido). */
    private void garantir(float altura) {
        if (y + altura > PdfSimples.A4_ALTURA - RODAPE - 10) {
            pdf.novaPagina();
            cabecalho(false);
        }
    }

    private void cabecalho(boolean completo) {
        Empresa e = p.empresa;
        pdf.retangulo(0, 0, PdfSimples.A4_LARGURA, 6, AZUL_ESCURO);
        pdf.retangulo(0, 6, PdfSimples.A4_LARGURA, 2, LARANJA);

        float caixaW = 190, caixaX = M + W - caixaW;
        float yTop = 26;

        if (!completo) {
            pdf.texto(nomeEmpresa(), M, yTop + 12, 12, true, AZUL_ESCURO);
            pdf.textoDireita("ORDEM DE ENTREGA  •  PEDIDO Nº " + p.numero + "  (continuação)",
                    M + W, yTop + 12, 9, true, AZUL);
            pdf.linha(M, yTop + 22, M + W, yTop + 22, 0.8f, BORDA);
            y = yTop + 36;
            return;
        }

        // ---- empresa (esquerda)
        float ly = yTop + 14;
        float larguraEsq = W - caixaW - 16;
        // 1.28.0: logo no comeco (Cadastro da Empresa > dados dos documentos; sem ele, o logo do DANFE)
        DadosDocumento dd = DadosDocumento.atual();
        float xt = M;
        java.awt.image.BufferedImage logo = dd.logoImagem();
        if (logo != null) {
            float lh = 78, lw = Math.min(110, lh * logo.getWidth() / (float) Math.max(1, logo.getHeight()));
            lh = lw * logo.getHeight() / (float) Math.max(1, logo.getWidth());
            pdf.imagem(logo, M, yTop - 4, lw, lh);
            xt = M + lw + 12;
            larguraEsq -= lw + 12;
            ly = Math.max(ly, yTop + 10);
        }
        // 1.28.0: titulo = RAZAO SOCIAL (sem nome fantasia); a letra diminui para caber
        String titulo = nomeEmpresa();
        float tamTit = 17;
        while (tamTit > 13 && PdfSimples.larguraTexto(titulo, true, tamTit) > larguraEsq) tamTit -= 0.5f;
        java.util.List<String> linTit = PdfSimples.quebrar(titulo, true, tamTit, larguraEsq);
        for (int i = 0; i < Math.min(2, linTit.size()); i++) {
            if (i > 0) ly += tamTit + 1;
            pdf.texto(PdfSimples.cortar(linTit.get(i), true, tamTit, larguraEsq), xt, ly, tamTit, true, AZUL_ESCURO);
        }
        ly += 15;
        String docs = juntar("   ", e.cnpj.isEmpty() ? "" : "CNPJ: " + e.cnpj, e.ie.isEmpty() ? "" : "IE: " + e.ie);
        if (!docs.isEmpty()) { pdf.texto(docs, xt, ly, 8.5f, false, TEXTO); ly += 11; }
        String end = juntar(" - ", e.endereco, e.bairro);
        if (!end.isEmpty()) { pdf.texto(PdfSimples.cortar(end, false, 8.5f, larguraEsq), xt, ly, 8.5f, false, SUAVE); ly += 11; }
        String cid = juntar(" - ", juntar("/", e.cidade, e.uf), e.cep.isEmpty() ? "" : "CEP " + e.cep);
        if (!cid.isEmpty()) { pdf.texto(cid, xt, ly, 8.5f, false, SUAVE); ly += 11; }
        String cont = juntar("   ", e.telefone.isEmpty() ? "" : "Fone: " + e.telefone, e.email.toLowerCase());
        if (!cont.isEmpty()) { pdf.texto(PdfSimples.cortar(cont, false, 8.5f, larguraEsq), xt, ly, 8.5f, false, SUAVE); ly += 11; }
        int nl = 0;   // 1.28.0: outros telefones, WhatsApp, redes sociais, site
        for (String l : dd.linhasTexto()) {
            if (++nl > 6) break;
            pdf.texto(PdfSimples.cortar(l, nl == 1, 8.5f, larguraEsq), xt, ly, 8.5f, nl == 1, nl == 1 ? AZUL : TEXTO);
            ly += 11;
        }

        // ---- caixa do documento (direita)
        float cy = yTop - 4;
        pdf.retangulo(caixaX, cy, caixaW, 22, AZUL_ESCURO);
        pdf.textoCentro("ORDEM DE ENTREGA", caixaX + caixaW / 2, cy + 15, 11, true, BRANCO);
        pdf.retangulo(caixaX, cy + 22, caixaW, 96, FUNDO);
        pdf.moldura(caixaX, cy, caixaW, 118, 0.8f, BORDA);
        pdf.textoCentro("PEDIDO Nº " + p.numero, caixaX + caixaW / 2, cy + 40, 14, true, AZUL_ESCURO);
        pdf.texto("Emissão:", caixaX + 10, cy + 56, 8, false, SUAVE);
        pdf.textoDireita(DATA_HORA.format(p.data), caixaX + caixaW - 10, cy + 56, 8.5f, true, TEXTO);
        pdf.texto("Data de retorno:", caixaX + 10, cy + 69, 8, false, SUAVE);
        pdf.textoDireita(p.dataRetorno != null ? DATA.format(p.dataRetorno) : "____/____/______",
                caixaX + caixaW - 10, cy + 69, 8.5f, true, p.dataRetorno != null ? LARANJA : TEXTO);
        String cod = String.valueOf(p.numero);
        float bw = PdfSimples.larguraCodigoBarras(cod, 1.1f);
        pdf.codigoBarras(cod, caixaX + (caixaW - bw) / 2, cy + 76, 26, 1.1f);
        pdf.textoCentro("Documento sem valor fiscal", caixaX + caixaW / 2, cy + 113, 6.5f, false, SUAVE);

        y = Math.max(ly, cy + 118) + 14;
    }

    private String nomeEmpresa() {
        Empresa e = p.empresa;
        return !e.razao.isEmpty() ? e.razao : !e.fantasia.isEmpty() ? e.fantasia : "EMPRESA";
    }

    private void tituloSecao(String titulo) {
        garantir(30);
        pdf.retangulo(M, y, W, 16, FUNDO);
        pdf.retangulo(M, y, 3, 16, AZUL);
        pdf.texto(titulo, M + 9, y + 11.5f, 8.5f, true, AZUL_ESCURO);
        y += 22;
    }

    /** Rótulo pequeno em cima e valor embaixo. */
    private void campo(String rotulo, String valor, float x, float largura) {
        pdf.texto(rotulo.toUpperCase(), x, y, 6.5f, true, SUAVE);
        pdf.texto(PdfSimples.cortar(valor == null || valor.isEmpty() ? "-" : valor, false, 9.5f, largura - 6),
                x, y + 11, 9.5f, false, TEXTO);
    }

    private void blocoCliente() {
        Cliente c = p.cliente;
        tituloSecao("DADOS DO CLIENTE");
        float col = W / 4;
        campo("Cliente", (c.id.isEmpty() ? "" : c.id + " - ") + c.nome, M + 4, col * 3);
        campo("CPF / CNPJ", c.doc, M + 4 + col * 3, col);
        y += 26;
        campo("RG / Inscrição estadual", c.ieRg, M + 4, col);
        campo("Telefone", c.telefone, M + 4 + col, col);
        campo("E-mail", c.email.toLowerCase(), M + 4 + col * 2, col * 2);
        y += 28;

        tituloSecao("ENDEREÇO DE ENTREGA");
        List<String> linhas = PdfSimples.quebrar(p.enderecoEntrega.isEmpty() ? "-" : p.enderecoEntrega,
                true, 10, W - 12);
        for (String l : linhas) {
            pdf.texto(l, M + 4, y + 2, 10, true, TEXTO);
            y += 13;
        }
        y += 10;
    }

    /**
     * 1.31.1: quadro grande de ENTREGA / RETIRADA: data de entrega e data de retirada em letra grande
     * (sem data = linha para preencher a mao) e espaco para horario e responsavel.
     */
    private void blocoEntrega() {
        float h = 84;
        garantir(h + 10);
        pdf.retangulo(M, y, W, h, LARANJA_FUNDO);
        pdf.retangulo(M, y, W, 18, LARANJA);
        pdf.moldura(M, y, W, h, 0.8f, PdfSimples.rgb(240, 200, 170));
        pdf.texto("ENTREGA / RETIRADA", M + 9, y + 12.5f, 9, true, BRANCO);
        float meio = W / 2;
        String[] rot = {"DATA DE ENTREGA", "DATA DE RETIRADA"};
        Date[] datas = {p.dataEntrega, p.dataRetirada};
        for (int i = 0; i < 2; i++) {
            float x = M + 12 + i * meio;
            pdf.texto(rot[i], x, y + 33, 7.5f, true, SUAVE);
            pdf.texto(datas[i] != null ? DATA.format(datas[i]) : "____/____/______", x, y + 54, 18, true,
                    datas[i] != null ? AZUL_ESCURO : TEXTO);
            pdf.texto("Horário: ____:____    Responsável: ____________________", x, y + 74, 8, false, TEXTO);
        }
        pdf.linha(M + meio, y + 24, M + meio, y + h - 6, 0.6f, PdfSimples.rgb(240, 200, 170));
        y += h + 12;
    }

    private static final float[] COLS = {26, 56, 0, 28, 44, 64, 70}; // 0 = descrição (resto)
    private static final String[] TITULOS = {"ITEM", "CÓDIGO", "DESCRIÇÃO", "UN", "QTD", "VL. UNIT.", "TOTAL"};

    private float[] colunasX() {
        float fixo = 0;
        for (float w : COLS) fixo += w;
        float[] xs = new float[COLS.length + 1];
        xs[0] = M;
        for (int i = 0; i < COLS.length; i++) xs[i + 1] = xs[i] + (COLS[i] == 0 ? W - fixo : COLS[i]);
        return xs;
    }

    private void cabecalhoTabela(float[] xs) {
        pdf.retangulo(M, y, W, 16, AZUL_ESCURO);
        for (int i = 0; i < TITULOS.length; i++) {
            boolean dir = i >= 4;
            if (dir) pdf.textoDireita(TITULOS[i], xs[i + 1] - 5, y + 11, 7.5f, true, BRANCO);
            else pdf.texto(TITULOS[i], xs[i] + 5, y + 11, 7.5f, true, BRANCO);
        }
        y += 16;
    }

    private void blocoItens() {
        tituloSecao("ITENS DO PEDIDO");
        float[] xs = colunasX();
        float largDesc = xs[3] - xs[2] - 10;
        cabecalhoTabela(xs);

        boolean zebra = false;
        for (Item it : p.itens) {
            List<String> desc = PdfSimples.quebrar(it.descricao, false, 8.5f, largDesc);
            String extra = null;
            if (it.comodato) {
                extra = "EM COMODATO" + (it.unidades.isEmpty() ? "" : "  •  Unidade(s): " + String.join(", ", it.unidades));
            }
            float h = 8 + desc.size() * 10.5f + (extra != null ? 10 : 0) + 2;
            if (y + h > PdfSimples.A4_ALTURA - RODAPE - 10) {
                pdf.novaPagina();
                cabecalho(false);
                cabecalhoTabela(xs);
            }
            if (zebra) pdf.retangulo(M, y, W, h, ZEBRA);
            zebra = !zebra;

            float base = y + 12;
            pdf.texto(String.format("%03d", it.numero), xs[0] + 5, base, 8.5f, false, TEXTO);
            pdf.texto(it.codigoImpresso.isEmpty() ? it.codigo : it.codigoImpresso, xs[1] + 5, base, 8.5f, false, TEXTO);
            float ly = base;
            for (String l : desc) {
                pdf.texto(l, xs[2] + 5, ly, 8.5f, it.comodato, TEXTO);
                ly += 10.5f;
            }
            if (extra != null) {
                pdf.texto(PdfSimples.cortar(extra, true, 7, largDesc), xs[2] + 5, ly - 1, 7, true, LARANJA);
            }
            pdf.texto(it.unidade, xs[3] + 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(QTD.format(it.quantidade), xs[5] - 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(MOEDA.format(it.unitario), xs[6] - 5, base, 8.5f, false, TEXTO);
            pdf.textoDireita(MOEDA.format(it.total), xs[7] - 5, base, 8.5f, true, TEXTO);
            y += h;
            pdf.linha(M, y, M + W, y, 0.4f, BORDA);
        }
        y += 6;
    }

    private void blocoTotais() {
        garantir(70);
        double qtd = 0;
        for (Item it : p.itens) qtd += it.quantidade;

        // esquerda: pagamento e vendedor
        pdf.texto("FORMA DE PAGAMENTO", M + 4, y + 8, 6.5f, true, SUAVE);
        pdf.texto(p.formaPagamento.isEmpty() ? "-" : p.formaPagamento.toUpperCase(), M + 4, y + 20, 10, true, TEXTO);
        pdf.texto("VENDEDOR", M + 170, y + 8, 6.5f, true, SUAVE);
        pdf.texto(p.vendedor.isEmpty() ? "-" : p.vendedor.toUpperCase(), M + 170, y + 20, 10, false, TEXTO);

        // direita: caixa de totais
        float bw = 200, bx = M + W - bw;
        pdf.retangulo(bx, y, bw, 52, FUNDO);
        pdf.moldura(bx, y, bw, 52, 0.8f, BORDA);
        pdf.texto("Quantidade de itens", bx + 10, y + 15, 8.5f, false, SUAVE);
        pdf.textoDireita(p.itens.size() + " (" + QTD.format(qtd) + " un.)", bx + bw - 10, y + 15, 8.5f, false, TEXTO);
        pdf.linha(bx + 10, y + 22, bx + bw - 10, y + 22, 0.4f, BORDA);
        pdf.texto("VALOR TOTAL", bx + 10, y + 40, 10, true, AZUL_ESCURO);
        pdf.textoDireita(MOEDA.format(p.total), bx + bw - 10, y + 41, 14, true, AZUL_ESCURO);
        y += 64;
    }

    private void blocoEquipamentos() {
        tituloSecao("EQUIPAMENTOS EM COMODATO");
        float[] xs = {M, M + 230, M + 340, M + 430, M + W};
        String[] tit = {"EQUIPAMENTO", "IDENTIFICAÇÃO", "SAÍDA", "RETORNO PREVISTO"};
        garantir(40);
        pdf.retangulo(M, y, W, 15, LARANJA);
        for (int i = 0; i < tit.length; i++) pdf.texto(tit[i], xs[i] + 5, y + 10.5f, 7.5f, true, BRANCO);
        y += 15;

        List<Equipamento> lista = new ArrayList<>(p.equipamentos);
        if (lista.isEmpty()) { // produto em comodato ainda sem unidade identificada
            for (Item it : p.itens) {
                if (!it.comodato) continue;
                Equipamento eq = new Equipamento();
                eq.descricao = it.descricao;
                eq.identificacao = "____________";
                lista.add(eq);
            }
        }
        for (Equipamento eq : lista) {
            garantir(18);
            pdf.texto(PdfSimples.cortar(eq.descricao, true, 8.5f, xs[1] - xs[0] - 10), xs[0] + 5, y + 12, 8.5f, true, TEXTO);
            pdf.texto(eq.identificacao, xs[1] + 5, y + 12, 8.5f, false, TEXTO);
            pdf.texto(eq.saida != null ? DATA.format(eq.saida) : DATA.format(p.data), xs[2] + 5, y + 12, 8.5f, false, TEXTO);
            pdf.texto(eq.retirada != null ? DATA.format(eq.retirada) : p.dataRetorno != null ? DATA.format(p.dataRetorno) : "____/____/______",
                    xs[3] + 5, y + 12, 8.5f, true, LARANJA);
            y += 18;
            pdf.linha(M, y, M + W, y, 0.4f, BORDA);
        }
        y += 10;
    }

    private void blocoTermo() {
        String retorno = p.dataRetorno != null ? DATA.format(p.dataRetorno) : "indicada neste documento";
        String texto =
                "O(s) equipamento(s) relacionado(s) acima é(são) cedido(s) ao cliente em regime de COMODATO "
                        + "(empréstimo gratuito para uso) e permanece(m) de propriedade de " + nomeEmpresa() + ".\n"
                        + "O(s) equipamento(s) em comodato DEVERÁ(ÃO) RETORNAR PARA O LOCAL DE ORIGEM EM PERFEITAS "
                        + "CONDIÇÕES de uso, funcionamento e limpeza, ACOMPANHADO(S) DE TODAS AS PEÇAS ADICIONAIS "
                        + "entregues (torneiras, mangueiras, conexões, engates, reguladores, bandejas e demais "
                        + "acessórios), até a data de retorno " + retorno + ".\n"
                        + "Danos, extravio ou falta de peças poderão ser cobrados do cliente conforme o valor "
                        + "de reparo ou reposição.";
        List<String> linhas = PdfSimples.quebrar(texto, false, 8.5f, W - 24);
        float h = 26 + linhas.size() * 11 + 8;
        garantir(h + 6);
        pdf.retangulo(M, y, W, h, LARANJA_FUNDO);
        pdf.retangulo(M, y, 3, h, LARANJA);
        pdf.moldura(M, y, W, h, 0.6f, PdfSimples.rgb(240, 200, 170));
        pdf.texto("TERMO DE COMODATO - DEVOLUÇÃO DO EQUIPAMENTO", M + 12, y + 16, 9, true, LARANJA);
        float ly = y + 30;
        for (String l : linhas) {
            pdf.texto(l, M + 12, ly, 8.5f, false, TEXTO);
            ly += 11;
        }
        y += h + 12;
    }

    private void blocoObservacoes() {
        tituloSecao("OBSERVAÇÕES");
        // 1.10.0: o que vai junto com cada chopeira (ficha / kit + codigos lidos)
        StringBuilder obs = new StringBuilder(p.observacoes == null ? "" : p.observacoes.trim());
        for (Equipamento eq : p.equipamentos) {
            if (eq.acompanha.isEmpty()) continue;
            if (obs.length() > 0) obs.append("\n");
            obs.append(eq.identificacao).append(" - ").append(eq.acompanha);
        }
        if (obs.length() > 0) {
            for (String l : PdfSimples.quebrar(obs.toString(), false, 9, W - 12)) {
                garantir(12);
                pdf.texto(l, M + 4, y + 2, 9, false, TEXTO);
                y += 12;
            }
            y += 6;
        } else {
            for (int i = 0; i < 2; i++) {
                garantir(18);
                pdf.linha(M + 4, y + 10, M + W - 4, y + 10, 0.5f, BORDA);
                y += 18;
            }
            y += 4;
        }
    }

    private void blocoAssinaturas() {
        garantir(92);
        y += 26;
        float meio = W / 2;
        float l1 = M + 10, l2 = M + meio + 20, larg = meio - 40;
        pdf.linha(l1, y, l1 + larg, y, 0.8f, TEXTO);
        pdf.linha(l2, y, l2 + larg, y, 0.8f, TEXTO);
        pdf.textoCentro("ENTREGUE POR", l1 + larg / 2, y + 11, 8, true, TEXTO);
        pdf.textoCentro(nomeEmpresa(), l1 + larg / 2, y + 21, 7.5f, false, SUAVE);
        pdf.textoCentro("RECEBIDO POR (CLIENTE)", l2 + larg / 2, y + 11, 8, true, TEXTO);
        pdf.textoCentro("Declaro ter recebido os itens acima em perfeitas condições.", l2 + larg / 2, y + 21, 6.5f, false, SUAVE);
        y += 36;
        pdf.texto("Nome legível: ___________________________", l2, y, 8, false, TEXTO);
        y += 14;
        pdf.texto("RG / CPF: ______________   Data: ____/____/______", l2, y, 8, false, TEXTO);
        y += 10;
    }

    private void rodapes() {
        int total = pdf.numeroPaginas();
        for (int i = 0; i < total; i++) {
            pdf.irParaPagina(i);
            float ry = PdfSimples.A4_ALTURA - RODAPE + 10;
            pdf.linha(M, ry, M + W, ry, 0.6f, BORDA);
            pdf.texto("Ordem de entrega - documento sem valor fiscal  •  Emitido em "
                            + DATA_HORA.format(new Date()) + (p.emitidoPor.isEmpty() ? "" : " por " + p.emitidoPor),
                    M, ry + 12, 7, false, SUAVE);
            pdf.textoDireita("Pedido Nº " + p.numero + "  •  Página " + (i + 1) + " de " + total,
                    M + W, ry + 12, 7, true, SUAVE);
        }
    }

    // =========================================================================
    // TELA: pergunta data de retorno / endereço / observações e abre o PDF
    // =========================================================================
    public static void emitirPerguntandoPedido(Component pai, String usuario) {
        String n = JOptionPane.showInputDialog(pai, "Número do pedido (venda):", "Pedido A4 / Ordem de Entrega",
                JOptionPane.QUESTION_MESSAGE);
        if (n == null || n.trim().isEmpty()) return;
        try {
            emitir(pai, Long.parseLong(n.trim().replaceAll("\\D", "")), usuario);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(pai, "Número de pedido inválido.", "Pedido A4", JOptionPane.WARNING_MESSAGE);
        }
    }

    public static void emitir(Component pai, long idVenda, String usuario) {
        Pedido p;
        try {
            if (pai != null) pai.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            p = carregar(idVenda);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Não foi possível carregar o pedido " + idVenda + ":\n" + e.getMessage(),
                    "Pedido A4", JOptionPane.ERROR_MESSAGE);
            return;
        } finally {
            if (pai != null) pai.setCursor(Cursor.getDefaultCursor());
        }
        p.emitidoPor = usuario == null ? "" : usuario;

        // ---- diálogo
        Calendar amanha = Calendar.getInstance();
        amanha.add(Calendar.DAY_OF_MONTH, 1);
        JTextField txtRetorno = new JTextField(DATA.format(amanha.getTime()), 10);
        JTextArea txtEndereco = new JTextArea(p.enderecoEntrega, 3, 42);
        txtEndereco.setLineWrap(true);
        txtEndereco.setWrapStyleWord(true);
        JTextArea txtObs = new JTextArea(p.observacoes, 3, 42);   // 1.31.1: ja vem com a observacao da nota
        JTextField txtEntrega = new JTextField(p.dataEntrega == null ? "" : DATA.format(p.dataEntrega), 10);
        JTextField txtRetirada = new JTextField(p.dataRetirada == null ? "" : DATA.format(p.dataRetirada), 10);
        txtObs.setLineWrap(true);
        txtObs.setWrapStyleWord(true);

        JPanel painel = new JPanel(new GridBagLayout());
        painel.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2;
        JLabel info = new JLabel("<html><b>Pedido Nº " + p.numero + "</b> - " + html(p.cliente.nome)
                + "<br>" + p.itens.size() + " item(ns) - " + MOEDA.format(p.total)
                + (p.equipamentos.isEmpty() ? "" : "<br><font color='#D66014'><b>" + p.equipamentos.size()
                + " equipamento(s) em comodato</b></font>") + "</html>");
        painel.add(info, g);
        g.gridwidth = 1; g.gridy++;
        painel.add(new JLabel("Data de retorno:"), g);
        g.gridx = 1;
        JPanel pRet = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pRet.add(txtRetorno);
        pRet.add(new JLabel("   (dd/mm/aaaa - deixe em branco para preencher à mão)"));
        painel.add(pRet, g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Data de entrega:"), g);
        g.gridx = 1;
        JPanel pEnt = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pEnt.add(txtEntrega);
        pEnt.add(new JLabel("   Data de retirada: "));
        pEnt.add(txtRetirada);
        pEnt.add(new JLabel("   (em branco = preencher à mão)"));
        painel.add(pEnt, g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Endereço de entrega:"), g);
        g.gridx = 1;
        painel.add(new JScrollPane(txtEndereco), g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Observações:"), g);
        g.gridx = 1;
        painel.add(new JScrollPane(txtObs), g);

        while (true) {
            int op = JOptionPane.showConfirmDialog(pai, painel, "Pedido A4 / Ordem de Entrega",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (op != JOptionPane.OK_OPTION) return;
            String ret = txtRetorno.getText().trim();
            String campo = "Data de retorno";
            try {
                SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy");
                f.setLenient(false);
                p.dataRetorno = ret.isEmpty() ? null : f.parse(ret);
                campo = "Data de entrega";
                p.dataEntrega = txtEntrega.getText().trim().isEmpty() ? null : f.parse(txtEntrega.getText().trim());
                campo = "Data de retirada";
                p.dataRetirada = txtRetirada.getText().trim().isEmpty() ? null : f.parse(txtRetirada.getText().trim());
                break;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(pai, campo + " inválida. Use dd/mm/aaaa.", "Pedido A4",
                        JOptionPane.WARNING_MESSAGE);
            }
        }
        p.enderecoEntrega = txtEndereco.getText().trim().replace('\n', ' ');
        p.observacoes = txtObs.getText().trim();

        // ---- gera e abre
        try {
            File arq = new File(pastaPdf(), "PEDIDO_A4_" + p.numero + ".pdf");
            gerarPdf(p, arq);
            boolean abriu;
            try {
                Desktop.getDesktop().open(arq);
                abriu = true;
            } catch (Exception ex) {
                abriu = false;
            }
            // Botao de e-mail: cliente do pedido traz o e-mail do cadastro; sem cliente fica livre para digitar
            email.EnvioEmail.oferecerEnvio(pai, "Pedido A4",
                    (abriu ? "Pedido A4 nº " + p.numero + " gerado." : "PDF gerado em:\n" + arq.getAbsolutePath()),
                    email.EnvioEmail.documento(email.ConfigEmail.Tipo.PEDIDO, String.valueOf(p.numero))
                            .cliente(p.cliente.id, p.cliente.nome, p.cliente.email)
                            .anexo(arq));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Erro ao gerar o PDF:\n" + e.getMessage(), "Pedido A4",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    // =========================================================================
    // AUXILIARES
    // =========================================================================
    private static String chavePrimaria(Connection c, String tabela, String... candidatas) throws SQLException {
        DatabaseMetaData md = c.getMetaData();
        try (ResultSet rs = md.getPrimaryKeys(c.getCatalog(), null, tabela)) {
            if (rs.next()) return rs.getString("COLUMN_NAME");
        }
        return candidatas[0];
    }

    private static Set<String> colunas(ResultSet rs) throws SQLException {
        Set<String> s = new HashSet<>();
        ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) s.add(md.getColumnLabel(i).toLowerCase());
        return s;
    }

    private static String texto(ResultSet rs, Set<String> cols, String... nomes) throws SQLException {
        for (String n : nomes) {
            if (cols.contains(n)) {
                String v = rs.getString(n);
                if (v != null && !v.trim().isEmpty()) return v.trim();
            }
        }
        return "";
    }

    private static double numero(ResultSet rs, Set<String> cols, String... nomes) throws SQLException {
        for (String n : nomes) if (cols.contains(n)) return rs.getDouble(n);
        return 0;
    }

    private static String juntar(String sep, String... partes) {
        StringBuilder sb = new StringBuilder();
        for (String s : partes) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(s.trim());
        }
        return sb.toString();
    }

    private static String formatarDoc(String d) {
        String n = d == null ? "" : d.replaceAll("\\D", "");
        if (n.length() == 11) return n.replaceFirst("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        if (n.length() == 14) return n.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        return d == null ? "" : d;
    }

    private static String formatarCep(String c) {
        String n = c == null ? "" : c.replaceAll("\\D", "");
        return n.length() == 8 ? n.substring(0, 5) + "-" + n.substring(5) : (c == null ? "" : c);
    }

    private static String nvl(String s) { return s == null ? "" : s.trim(); }

    private static String html(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Teste rápido: gera o PDF do pedido informado. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> emitirPerguntandoPedido(null, "TESTE"));
    }
}
