package visao;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.28.0: o que vai a mais nos documentos da empresa (Ordem de Entrega / Pedido A4 e Orcamento):
 *  - LOGO no comeco (o da tela "Dados dos documentos"; sem ele, o mesmo do DANFE - LOGO_DANFE);
 *  - LINHAS abaixo do nome da empresa: outros telefones, WhatsApp, Instagram, site... (uma por linha);
 *  - PIX em letra grande com QR Code para pagamento (com o valor do documento, se marcado).
 * Tabela empresa_documento (uma linha, id = 1). Editada no Cadastro da Empresa.
 */
public final class DadosDocumento {

    public String linhas = "";
    public byte[] logo;                     // PNG/JPG; null = usa o logo do DANFE
    public boolean pixMostrar = false;
    public String pixChave = "", pixNome = "", pixCidade = "", pixTexto = "";
    public boolean pixComValor = true;
    public String atualizado = "", usuario = "";

    private transient BufferedImage logoLido;
    private static volatile DadosDocumento cache;
    private static volatile long cacheEm;

    public static synchronized void garantir(Connection c) throws Exception {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS empresa_documento ("
                    + " id INT NOT NULL PRIMARY KEY,"
                    + " linhas TEXT NULL,"
                    + " logo LONGBLOB NULL,"
                    + " pix_mostrar TINYINT(1) NOT NULL DEFAULT 0,"
                    + " pix_chave VARCHAR(77) NULL,"
                    + " pix_nome VARCHAR(25) NULL,"
                    + " pix_cidade VARCHAR(15) NULL,"
                    + " pix_texto VARCHAR(150) NULL,"
                    + " pix_com_valor TINYINT(1) NOT NULL DEFAULT 1,"
                    + " atualizado DATETIME NULL,"
                    + " usuario VARCHAR(60) NULL)");
        }
    }

    /** Dados atuais (guardados por 1 minuto). Nunca null; sem tabela = tudo vazio. */
    public static DadosDocumento atual() {
        DadosDocumento d = cache;
        if (d != null && System.currentTimeMillis() - cacheEm < 60_000) return d;
        d = new DadosDocumento();
        try (Connection c = util.Conexao.getConexao()) {
            garantir(c);
            try (PreparedStatement ps = c.prepareStatement("SELECT linhas, logo, pix_mostrar, pix_chave, pix_nome, pix_cidade, pix_texto, "
                    + "pix_com_valor, DATE_FORMAT(atualizado,'%d/%m/%Y %H:%i'), usuario FROM empresa_documento WHERE id = 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    d.linhas = nvl(rs.getString(1));
                    d.logo = rs.getBytes(2);
                    d.pixMostrar = rs.getInt(3) == 1;
                    d.pixChave = nvl(rs.getString(4)).trim();
                    d.pixNome = nvl(rs.getString(5)).trim();
                    d.pixCidade = nvl(rs.getString(6)).trim();
                    d.pixTexto = nvl(rs.getString(7)).trim();
                    d.pixComValor = rs.getInt(8) == 1;
                    d.atualizado = nvl(rs.getString(9));
                    d.usuario = nvl(rs.getString(10));
                } else {
                    sugerirPixDaConta(d);
                }
            }
        } catch (Exception e) {
            System.err.println("[Documentos] Dados extras nao carregados: " + e.getMessage());
        }
        cache = d;
        cacheEm = System.currentTimeMillis();
        return d;
    }

    /** Primeira vez: preenche o PIX com a conta PIX padrao do sistema (se houver). */
    private static void sugerirPixDaConta(DadosDocumento d) {
        try {
            pix.PixConta conta = new pix.PixRepository().contaPadrao();
            if (conta == null) return;
            d.pixChave = nvl(conta.chave).trim();
            d.pixNome = nvl(conta.nomeRecebedor).trim();
            d.pixCidade = nvl(conta.cidadeRecebedor).trim();
        } catch (Throwable ignored) { }
    }

    public void salvar(String usuario) throws Exception {
        if (pixMostrar) {
            if (pixChave.trim().isEmpty()) throw new IllegalArgumentException("Informe a chave PIX.");
            if (pixNome.trim().isEmpty()) throw new IllegalArgumentException("Informe o nome do recebedor (como esta no banco).");
            if (pixCidade.trim().isEmpty()) throw new IllegalArgumentException("Informe a cidade do recebedor.");
        }
        try (Connection c = util.Conexao.getConexao()) {
            garantir(c);
            try (PreparedStatement ps = c.prepareStatement("REPLACE INTO empresa_documento (id, linhas, logo, pix_mostrar, pix_chave, pix_nome, "
                    + "pix_cidade, pix_texto, pix_com_valor, atualizado, usuario) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), ?)")) {
                ps.setString(1, linhas == null ? "" : linhas.trim());
                ps.setBytes(2, logo);
                ps.setInt(3, pixMostrar ? 1 : 0);
                ps.setString(4, corta(pixChave.trim(), 77));
                ps.setString(5, corta(pixNome.trim(), 25));
                ps.setString(6, corta(pixCidade.trim(), 15));
                ps.setString(7, corta(pixTexto.trim(), 150));
                ps.setInt(8, pixComValor ? 1 : 0);
                ps.setString(9, corta(usuario, 60));
                ps.executeUpdate();
            }
        }
        cache = null;
    }

    // ------------------------------------------------------------------ uso nos documentos

    /** Logo dos documentos: o desta tela ou, sem ele, o do DANFE. null se nenhum. */
    public BufferedImage logoImagem() {
        if (logoLido != null) return logoLido;
        if (logo != null && logo.length > 0) {
            try { logoLido = javax.imageio.ImageIO.read(new ByteArrayInputStream(logo)); } catch (Exception ignored) { }
            if (logoLido != null) return logoLido;
        }
        return LogoSistema.imagem();
    }

    /** Linhas para baixo do nome da empresa (sem as vazias). */
    public List<String> linhasTexto() {
        List<String> l = new ArrayList<>();
        for (String s : (linhas == null ? "" : linhas).split("\\r?\\n")) if (!s.trim().isEmpty()) l.add(s.trim());
        return l;
    }

    public boolean temPix() {
        return pixMostrar && !pixChave.trim().isEmpty() && !pixNome.trim().isEmpty() && !pixCidade.trim().isEmpty();
    }

    /** Copia e cola do PIX (BR Code estatico). valor null/0 = cliente digita o valor. */
    public String pixPayload(BigDecimal valor, String identificador) {
        return pix.PixBrCode.estatico(pixChave.trim(), pixNome, pixCidade, pixComValor ? valor : null, identificador, null);
    }

    /**
     * Desenha o quadro do PIX (QR Code a esquerda, chave em letra grande a direita) a partir de y.
     * @return altura usada (0 se nao houver PIX configurado)
     */
    public float desenharPix(PdfSimples pdf, float x, float y, float w, BigDecimal valor, String identificador,
                             float[] corFundo, float[] corBorda, float[] corTitulo, float[] corTexto, float[] corSuave) {
        if (!temPix()) return 0;
        // 1.28.0: quadro compacto (QR mais ou menos do tamanho do codigo de barras do cabecalho)
        float h = 74, qr = 64;
        pdf.retangulo(x, y, w, h, corFundo);
        pdf.moldura(x, y, w, h, 0.8f, corBorda);
        try {
            BufferedImage img = pix.PixQrImagem.gerar(pixPayload(valor, identificador), 300);
            pdf.imagem(img, x + 5, y + 5, qr, qr);
        } catch (Exception e) {
            pdf.texto("QR Code indisponivel: " + e.getMessage(), x + 8, y + 38, 7, false, corSuave);
        }
        float tx = x + qr + 14, tw = w - qr - 22, ty = y + 16;
        pdf.texto("PAGUE COM PIX", tx, ty, 12, true, corTitulo);
        ty += 15;
        float tam = 12;
        while (tam > 8 && PdfSimples.larguraTexto("Chave PIX: " + pixChave, true, tam) > tw) tam -= 0.5f;
        pdf.texto(PdfSimples.cortar("Chave PIX: " + pixChave, true, tam, tw), tx, ty, tam, true, corTexto);
        ty += 12;
        String fav = "Favorecido: " + pixNome.toUpperCase();
        if (pixComValor && valor != null && valor.signum() > 0) fav += "     Valor: " + pix.PixConta.reais(valor);
        pdf.texto(PdfSimples.cortar(fav, false, 8, tw), tx, ty, 8, false, corTexto);
        ty += 11;
        String dica = pixTexto.isEmpty() ? "Abra o app do banco > Pix > Ler QR Code (ou copie a chave acima)." : pixTexto;
        for (String l : PdfSimples.quebrar(dica, false, 7, tw)) {
            if (ty > y + h - 3) break;
            pdf.texto(l, tx, ty, 7, false, corSuave);
            ty += 9;
        }
        return h;
    }

    private static String corta(String s, int max) { return s == null ? null : s.length() > max ? s.substring(0, max) : s; }

    private static String nvl(String s) { return s == null ? "" : s; }
}
