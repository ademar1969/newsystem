package entrada;

import servico.CertificadoA1Service;
import servico.CertificadoSessao;

import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * 1.14.0 - MATRIZ E FILIAIS NA ENTRADA DE NOTAS
 *
 * Lojas da empresa que podem receber notas de compra: o emitente deste computador (emitente.properties)
 * e as empresas/filiais da tela Empresas (tabela empresa, com o certificado A1 e a senha de cada uma).
 * Tudo fica registrado na matriz; a nota de qualquer uma delas entra no MESMO estoque deste sistema.
 *
 * certificado(): carrega o certificado da loja com a senha gravada no cadastro, sem perguntar nada.
 * Só pede o arquivo/senha se não houver certificado cadastrado ou se ele não abrir.
 */
public final class LojasEmpresa {

    private static final Preferences PREFS = Preferences.userNodeForPackage(DialogoBaixarSefaz.class);

    /** Uma loja (matriz ou filial) com o certificado cadastrado. */
    public static final class Loja {
        public String cnpj = "";
        public String nome = "";
        public String codigoFilial = "";
        public String certArquivo = "";
        public String certSenha = "";
        /** true = emitente deste computador (emitente.properties). */
        public boolean desteComputador;

        public boolean ehMatriz() {
            return cnpj.length() == 14 && cnpj.substring(8, 12).equals("0001");
        }

        public boolean temCertificado() {
            return !certArquivo.isEmpty() && new File(certArquivo).isFile();
        }

        public String rotulo() {
            String tipo = ehMatriz() ? "Matriz" : "Filial" + (codigoFilial.isEmpty() ? "" : " " + codigoFilial);
            return tipo + " - " + FornecedorRepository.formatarDocumento(cnpj) + (nome.isEmpty() ? "" : " - " + nome);
        }

        @Override public String toString() { return rotulo(); }
    }

    private LojasEmpresa() { }

    /** Emitente deste computador primeiro, depois as outras empresas/filiais (sem repetir o CNPJ). */
    public static List<Loja> listar() {
        List<Loja> lista = new ArrayList<>();
        try {
            fiscal.ConfigFiscal.carregar();
            String cnpj = fiscal.ConfigFiscal.CNPJ_EMITENTE;
            if (cnpj.length() == 14) {
                Loja l = new Loja();
                l.cnpj = cnpj;
                l.nome = fiscal.ConfigFiscal.NOME_EMITENTE;
                l.certArquivo = nv(fiscal.ConfigFiscal.CERT_PATH);
                l.certSenha = fiscal.ConfigFiscal.CERT_PASSWORD == null ? "" : fiscal.ConfigFiscal.CERT_PASSWORD;
                l.desteComputador = true;
                lista.add(l);
            }
        } catch (Throwable t) {
            System.err.println("[LojasEmpresa] emitente.properties indisponivel: " + t.getMessage());
            String cnpj = ConfigEntrada.CNPJ_LOJA;
            if (cnpj.length() == 14) {
                Loja l = new Loja();
                l.cnpj = cnpj;
                l.desteComputador = true;
                lista.add(l);
            }
        }
        String sql = "SELECT cnpj, razao_social, nome_fantasia, codigo_filial, nome_filial, cert_arquivo, cert_senha "
                + "FROM empresa ORDER BY codigo_filial, id";
        try (Connection c = util.Conexao.getConexao()) {
            visao.ManutencaoEmpresa.garantirColunas(c);
            try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String cnpj = nv(rs.getString("cnpj")).replaceAll("[^0-9A-Za-z]", "").toUpperCase();
                    if (cnpj.length() != 14) continue;
                    Loja l = porCnpj(lista, cnpj);
                    boolean nova = l == null;
                    if (nova) { l = new Loja(); l.cnpj = cnpj; }
                    if (l.nome.isEmpty()) {
                        l.nome = nv(rs.getString("nome_filial"));
                        if (l.nome.isEmpty()) l.nome = nv(rs.getString("nome_fantasia"));
                        if (l.nome.isEmpty()) l.nome = nv(rs.getString("razao_social"));
                    }
                    if (l.codigoFilial.isEmpty()) l.codigoFilial = nv(rs.getString("codigo_filial"));
                    String cert = nv(rs.getString("cert_arquivo")).replace('\\', '/');
                    if (!l.temCertificado() && !cert.isEmpty() && new File(cert).isFile()) {
                        l.certArquivo = cert;
                        l.certSenha = abrirSenha(rs.getString("cert_senha"));
                    }
                    if (nova) lista.add(l);
                }
            }
        } catch (Throwable t) {
            System.err.println("[LojasEmpresa] tabela empresa indisponivel: " + t.getMessage());
        }
        return lista;
    }

    public static Loja porCnpj(String cnpj) {
        return porCnpj(listar(), cnpj);
    }

    public static Loja porCnpj(List<Loja> lista, String cnpj) {
        String c = cnpj == null ? "" : cnpj.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        for (Loja l : lista) if (l.cnpj.equals(c)) return l;
        return null;
    }

    /** A loja do CNPJ; se não estiver cadastrada, uma loja só com o CNPJ (usa o certificado da mesma raiz). */
    public static Loja porCnpjOuAvulsa(String cnpj) {
        Loja l = porCnpj(cnpj);
        if (l != null) return l;
        l = new Loja();
        l.cnpj = cnpj == null ? "" : cnpj.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
        return l;
    }

    /** true se o CNPJ é o deste computador ou de uma empresa/filial cadastrada. */
    public static boolean ehDaEmpresa(String cnpj) {
        return porCnpj(cnpj) != null;
    }

    /**
     * Certificado para falar com a SEFAZ em nome da loja. Usa o certificado da própria loja; se ela não tiver,
     * o de outra loja da mesma raiz (a SEFAZ aceita a matriz consultar as filiais). A senha vem do cadastro.
     * Pergunta o arquivo/senha só se não houver certificado ou se ele não abrir.
     * @return o certificado carregado (servico.CertificadoSessao) ou null se o usuário cancelar.
     */
    public static CertificadoA1Service certificado(Component pai, Loja loja) {
        return certificado(pai, loja, true);
    }

    /** @param podePerguntar false = só tenta o cadastro, sem abrir janela (devolve null se não der). */
    public static CertificadoA1Service certificado(Component pai, Loja loja, boolean podePerguntar) {
        List<Loja> lista = listar();
        Loja dona = loja.temCertificado() ? loja : null;
        if (dona == null) {
            for (Loja l : lista) {
                if (l.temCertificado() && CertificadoSessao.raizCnpj(l.cnpj).equals(CertificadoSessao.raizCnpj(loja.cnpj))) {
                    if (dona == null || l.desteComputador) dona = l;
                }
            }
        }
        String motivo;
        if (dona != null) {
            if (CertificadoSessao.carregadoDe(dona.certArquivo)) return CertificadoSessao.get();
            if (!dona.certSenha.isEmpty()) {
                try {
                    CertificadoSessao.carregar(dona.certArquivo, dona.certSenha.toCharArray());
                    return CertificadoSessao.get();
                } catch (Exception e) {
                    motivo = "O certificado cadastrado de " + dona.rotulo() + " não abriu:\n" + e.getMessage()
                            + "\n(senha errada ou certificado vencido? Corrija em Cadastros > Empresas.)";
                }
            } else {
                motivo = "O certificado de " + dona.rotulo() + " está cadastrado sem a senha.";
            }
        } else if (CertificadoSessao.isCarregado()
                && CertificadoSessao.raizCnpj(CertificadoSessao.get().getCnpjTitular()).equals(CertificadoSessao.raizCnpj(loja.cnpj))) {
            return CertificadoSessao.get();   // já carregado à mão nesta sessão (mesma raiz)
        } else {
            motivo = "Não há certificado A1 cadastrado para " + loja.rotulo() + ".\n"
                    + "Cadastre em Cadastros > Empresas (ou na Configuração Fiscal do Emitente) para não precisar digitar.";
        }
        if (!podePerguntar) return null;
        String inicial = dona != null ? dona.certArquivo : PREFS.get("certificado", "");
        return pedirCertificado(pai, motivo, inicial);
    }

    /** Pede o arquivo e a senha (a senha não é gravada). @return o certificado carregado ou null. */
    public static CertificadoA1Service pedirCertificado(Component pai, String motivo, String arquivoInicial) {
        JTextField txtArq = new JTextField(arquivoInicial == null ? "" : arquivoInicial, 34);
        JPasswordField txtSenha = new JPasswordField(14);
        JButton bSel = new JButton("Selecionar...");
        bSel.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(txtArq.getText().isEmpty() ? null : new File(txtArq.getText()).getParentFile());
            fc.setFileFilter(new FileNameExtensionFilter("Certificado A1 (*.pfx, *.p12)", "pfx", "p12"));
            if (fc.showOpenDialog(pai) == JFileChooser.APPROVE_OPTION) txtArq.setText(fc.getSelectedFile().getAbsolutePath());
        });
        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 3;
        if (motivo != null && !motivo.isEmpty()) {
            f.add(new JLabel("<html>" + motivo.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</html>"), g);
        }
        g.gridwidth = 1;
        g.gridx = 0; g.gridy = 1; f.add(new JLabel("Arquivo do certificado (.pfx):"), g);
        g.gridx = 1; f.add(txtArq, g);
        g.gridx = 2; f.add(bSel, g);
        g.gridx = 0; g.gridy = 2; f.add(new JLabel("Senha do certificado:"), g);
        g.gridx = 1; f.add(txtSenha, g);
        txtSenha.addAncestorListener(new javax.swing.event.AncestorListener() {
            public void ancestorAdded(javax.swing.event.AncestorEvent e) { SwingUtilities.invokeLater(txtSenha::requestFocusInWindow); }
            public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });
        while (true) {
            int r = JOptionPane.showConfirmDialog(pai, f, "Certificado Digital A1", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) { txtSenha.setText(""); return null; }
            String arq = txtArq.getText().trim();
            if (arq.isEmpty() || !new File(arq).isFile()) {
                JOptionPane.showMessageDialog(pai, "Selecione o arquivo .pfx do certificado.", "Certificado", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            try {
                CertificadoSessao.carregar(arq, txtSenha.getPassword());
                PREFS.put("certificado", arq);
                return CertificadoSessao.get();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(pai, "Não foi possível abrir o certificado (senha errada?):\n" + e.getMessage(),
                        "Certificado", JOptionPane.WARNING_MESSAGE);
            } finally {
                txtSenha.setText("");
            }
        }
    }

    /** Senha gravada pela tela Empresas ("B64:..."). */
    static String abrirSenha(String s) {
        if (s == null || !s.startsWith("B64:")) return s == null ? "" : s;
        try {
            return new String(Base64.getDecoder().decode(s.substring(4)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private static String nv(String s) { return s == null ? "" : s.trim(); }
}
