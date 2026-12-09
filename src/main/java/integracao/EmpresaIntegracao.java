package integracao;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

/**
 * 1.18.0: dados da empresa (tabela empresa) e logo (o mesmo do DANFE) para o aplicativo da nuvem.
 * Envia so quando algo mudou (hash guardado no int_config). O logo vai reduzido (no maximo 360 px) em PNG.
 */
final class EmpresaIntegracao {

    static final String HASH = "HASH_EMPRESA_NUVEM";
    private static final int LADO_MAX = 360;

    private EmpresaIntegracao() { }

    /** Uma linha para o relatorio do agente, ou null quando nada mudou. Nunca lanca erro. */
    static String sincronizar(IntegracaoService svc) {
        try {
            Map<String, Object> dados = ler(svc.local());
            if (dados == null) return null;
            String logo = logoBase64();
            if (logo != null) dados.put("logo", logo);
            String hash = sha1(dados.toString());
            if (hash.equals(svc.local().config(HASH))) return null;
            svc.integrador().enviarEmpresa(dados);
            svc.local().gravarConfig(HASH, hash);
            return "Dados da empresa" + (logo != null ? " e logo" : "") + " enviados para o aplicativo da nuvem.";
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (m.contains("desconhecida")) return null;   // servidor antigo: sem a tela da empresa, segue sem avisar
            return "ERRO nos dados da empresa: " + m.replace('\n', ' ');
        }
    }

    private static Map<String, Object> ler(RepositorioFilial local) throws Exception {
        try (Connection c = local.conexao()) {
            Set<String> ce = RepositorioFilial.colunas(c, "empresa");
            if (!ce.contains("cnpj")) return null;
            String[] campos = {"razao_social", "nome_fantasia", "cnpj", "inscricao_estadual", "endereco", "logradouro", "bairro",
                    "cidade", "uf", "cep", "telefone", "email", "nome_filial"};
            StringBuilder sql = new StringBuilder("SELECT ");
            for (int i = 0; i < campos.length; i++)
                sql.append(i > 0 ? ", " : "").append(ce.contains(campos[i]) ? campos[i] : "NULL").append(" AS c").append(i);
            sql.append(" FROM empresa ORDER BY ").append(ce.contains("id") ? "id" : "cnpj").append(" LIMIT 1");
            try (PreparedStatement ps = c.prepareStatement(sql.toString()); ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Map<String, Object> m = new LinkedHashMap<>();
                String[] chaves = {"razao", "fantasia", "cnpj", "ie", "endereco", "logradouro", "bairro", "cidade", "uf", "cep", "fone", "email", "nomeFilial"};
                for (int i = 0; i < campos.length; i++) {
                    String v = rs.getString(i + 1);
                    m.put(chaves[i], v == null ? "" : v.trim());
                }
                m.put("cnpj", ((String) m.get("cnpj")).replaceAll("\\D", ""));
                // no cadastro da empresa 'logradouro' e a rua e 'endereco' e o numero
                String rua = (String) m.remove("logradouro"), num = (String) m.get("endereco");
                if (!rua.isEmpty()) m.put("endereco", num.isEmpty() ? rua : rua + ", " + num);
                return m;
            }
        }
    }

    /** Logo do sistema (LOGO_DANFE) reduzido, em PNG base64; null se nao houver. */
    static String logoBase64() {
        try {
            BufferedImage img = visao.LogoSistema.imagem();
            if (img == null) return null;
            int w = img.getWidth(), h = img.getHeight();
            double esc = Math.min(1.0, (double) LADO_MAX / Math.max(w, h));
            int nw = Math.max(1, (int) Math.round(w * esc)), nh = Math.max(1, (int) Math.round(h * esc));
            BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(img, 0, 0, nw, nh, null);
            g.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bo);
            return Base64.getEncoder().encodeToString(bo.toByteArray());
        } catch (Throwable e) {
            System.err.println("[Integracao] logo nao enviado: " + e.getMessage());
            return null;
        }
    }

    private static String sha1(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
