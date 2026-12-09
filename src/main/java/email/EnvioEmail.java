package email;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * ============================================================================
 *  ENVIO DE DOCUMENTOS POR E-MAIL - ponto unico usado por todas as telas
 * ============================================================================
 *  Uso nas telas:
 *      JButton b = EnvioEmail.botao(() -> EnvioEmail.documento(ConfigEmail.Tipo.ORCAMENTO, "123")
 *              .cliente(idCliente, nomeCliente, emailJaConhecido)
 *              .anexo(pdf));
 *  - Cliente informado: o e-mail vem do cadastro (ou do valor passado) e pode ser alterado.
 *  - Sem cliente: o campo "Para" fica livre para digitar.
 *  - O fornecedor do Documento pode devolver null para cancelar (ex.: nada selecionado).
 * ============================================================================
 */
public final class EnvioEmail {

    private EnvioEmail() { }

    /** Dados do documento a enviar. */
    public static class Documento {
        public final ConfigEmail.Tipo tipo;
        public final String numero;
        public String descricao = "";
        public String idCliente = "", nomeCliente = "", emailCliente = "";
        public final List<File> anexos = new ArrayList<>();
        public final Map<String, String> campos = new LinkedHashMap<>();

        Documento(ConfigEmail.Tipo tipo, String numero) {
            this.tipo = tipo == null ? ConfigEmail.Tipo.OUTRO : tipo;
            this.numero = numero == null ? "" : numero;
            this.descricao = this.tipo.descricao + (this.numero.isEmpty() ? "" : " nº " + this.numero);
        }

        /** Cliente do documento (id do cadastro; email opcional - se vazio busca no cadastro). */
        public Documento cliente(Object id, String nome, String email) {
            idCliente = id == null ? "" : String.valueOf(id).trim();
            if ("0".equals(idCliente)) idCliente = "";
            nomeCliente = nome == null ? "" : nome.trim();
            emailCliente = email == null ? "" : email.trim();
            return this;
        }

        public Documento descricao(String d) { if (d != null && !d.trim().isEmpty()) descricao = d.trim(); return this; }

        /** Anexo (arquivos inexistentes ou null sao ignorados). */
        public Documento anexo(File f) { if (f != null && f.isFile() && !anexos.contains(f)) anexos.add(f); return this; }

        /** Valor extra para a mensagem padrao, ex.: campo("valor", "R$ 10,00") -> {valor}. */
        public Documento campo(String nome, String valor) { campos.put(nome, valor == null ? "" : valor); return this; }
    }

    public static Documento documento(ConfigEmail.Tipo tipo, String numero) {
        return new Documento(tipo, numero);
    }

    /** Botao padrao "Enviar por e-mail" (mesmo visual em todas as telas). */
    public static JButton botao(Supplier<Documento> fonte) {
        return botao("Enviar por e-mail", fonte);
    }

    public static JButton botao(String texto, Supplier<Documento> fonte) {
        JButton b = new JButton("✉  " + texto);
        b.setBackground(new Color(0, 105, 120));
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.setToolTipText("Envia o documento por e-mail (configuração em Cadastros > Configuração de E-mail)");
        b.addActionListener(e -> {
            Documento d;
            try {
                d = fonte.get();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(b, "Não foi possível preparar o documento:\n" + ex.getMessage(), "E-mail",
                        JOptionPane.ERROR_MESSAGE);
                return;
            }
            if (d != null) abrir(b, d);
        });
        return b;
    }

    /**
     * Para telas que so geram/abrem o PDF: mostra a mensagem com os botoes "Enviar por e-mail" e "Fechar".
     * mensagem pode ser null ("Documento gerado.").
     */
    public static void oferecerEnvio(Component pai, String titulo, String mensagem, Documento d) {
        if (d == null) return;
        Object[] opcoes = {"\u2709  Enviar por e-mail", "Fechar"};
        int op = JOptionPane.showOptionDialog(pai, mensagem == null ? d.descricao + " gerado." : mensagem,
                titulo == null ? d.descricao : titulo, JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, opcoes, opcoes[1]);
        if (op == 0) abrir(pai, d);
    }

    /** Abre a tela de envio (modal). */
    public static void abrir(Component pai, Documento d) {
        if (d == null) return;
        new DialogoEmail(janela(pai), d).setVisible(true);
    }

    /** Janela dona (aceita null, a propria janela ou um componente dentro dela). */
    static Window janela(Component c) {
        if (c == null) return null;
        if (c instanceof Window) return (Window) c;
        return SwingUtilities.getWindowAncestor(c);
    }

    // =====================================================================
    // CLIENTE
    // =====================================================================
    /** E-mail do cadastro do cliente (vazio se nao houver). */
    public static String emailDoCliente(String idCliente) {
        if (idCliente == null || idCliente.trim().isEmpty() || "0".equals(idCliente.trim())) return "";
        try (Connection c = util.Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("SELECT email FROM cadastro WHERE id = ?")) {
            ps.setString(1, idCliente.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? rs.getString(1).trim() : "";
            }
        } catch (Exception e) {
            System.err.println("[E-mail] E-mail do cliente " + idCliente + ": " + e.getMessage());
            return "";
        }
    }

    /** Cliente do cadastro pelo CPF/CNPJ: {id, nome, email} ou null. */
    public static String[] clientePorDocumento(String cpfCnpj) {
        String d = cpfCnpj == null ? "" : cpfCnpj.replaceAll("[^0-9]", "");
        if (d.length() != 11 && d.length() != 14) return null;
        try (Connection c = util.Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("SELECT id, nome, email FROM cadastro "
                     + "WHERE REPLACE(REPLACE(REPLACE(cpf_cnpj,'.',''),'-',''),'/','') = ? LIMIT 1")) {
            ps.setString(1, d);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new String[]{rs.getString(1), rs.getString(2) == null ? "" : rs.getString(2),
                        rs.getString(3) == null ? "" : rs.getString(3)};
            }
        } catch (Exception e) {
            System.err.println("[E-mail] Cliente pelo documento: " + e.getMessage());
        }
        return null;
    }

    /** XML fiscal salvo pelo sistema (PASTA_NFCE/CNPJ/xml/CHAVE-sufixo.xml), ou null. sufixo: nfe, nfce... */
    public static File xmlFiscal(String chave, String sufixo) {
        try {
            fiscal.ConfigFiscal.carregar();
            File f = new File(new File(new File(fiscal.ConfigFiscal.PASTA_NFCE, fiscal.ConfigFiscal.CNPJ_EMITENTE), "xml"),
                    chave + "-" + sufixo + ".xml");
            return f.isFile() ? f : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Grava o e-mail no cadastro do cliente. */
    static void gravarEmailCliente(String idCliente, String email) throws Exception {
        try (Connection c = util.Conexao.getConexao();
             PreparedStatement ps = c.prepareStatement("UPDATE cadastro SET email = ? WHERE id = ?")) {
            ps.setString(1, email.trim());
            ps.setString(2, idCliente.trim());
            ps.executeUpdate();
        }
    }

    // =====================================================================
    // MENSAGEM PADRAO
    // =====================================================================
    static String preencher(String modelo, Documento d) {
        String empresa = "";
        try {
            fiscal.ConfigFiscal.carregar();
            empresa = fiscal.ConfigFiscal.NOME_EMITENTE;
        } catch (Throwable ignorado) { }
        String r = modelo == null ? "" : modelo;
        r = r.replace("{cliente}", d.nomeCliente.isEmpty() ? "cliente" : d.nomeCliente)
                .replace("{numero}", d.numero)
                .replace("{documento}", d.descricao)
                .replace("{empresa}", empresa == null ? "" : empresa)
                .replace("{data}", new SimpleDateFormat("dd/MM/yyyy").format(new Date()));
        for (Map.Entry<String, String> e : d.campos.entrySet()) r = r.replace("{" + e.getKey() + "}", e.getValue());
        // campo vazio (ex.: sem nome da empresa) nao deixa " - " sobrando no fim/inicio
        return r.replaceAll("[ \t]+-[ \t]*$", "").replaceAll("(?m)[ \t]+-[ \t]*$", "").replaceAll("^[ \t]*-[ \t]+", "").trim();
    }

    static String usuario() {
        try {
            String u = visao.SessaoUsuario.getInstancia().getUsuario();
            return u == null || u.trim().isEmpty() ? "SISTEMA" : u.trim();
        } catch (Throwable t) {
            return "SISTEMA";
        }
    }
}
