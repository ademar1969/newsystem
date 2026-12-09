package nfse;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.sql.Connection;

/**
 * Campos de SERVICO do cadastro de produto (NFS-e): "E servico", codigo de tributacao nacional, NBS,
 * codigo municipal e aliquota do ISS. Produto de servico sai na NFS-e, nao na NF-e / NFC-e.
 */
public class PainelServicoProduto extends JPanel {

    /** Sugestoes do codigo de tributacao nacional (6 numeros: item + subitem da LC 116 + desdobramento). */
    private static final String[] CODIGOS = {"",
            "010101 - Análise e desenvolvimento de sistemas",
            "010201 - Programação",
            "010501 - Licenciamento / cessão de uso de programas de computador",
            "010601 - Assessoria e consultoria em informática",
            "010701 - Suporte técnico em informática",
            "010801 - Páginas eletrônicas (sites)",
            "140101 - Conserto, manutenção e revisão de máquinas e equipamentos",
            "140201 - Assistência técnica",
            "140601 - Instalação e montagem de aparelhos, máquinas e equipamentos",
            "080201 - Instrução, treinamento e orientação",
            "170101 - Assessoria ou consultoria"};

    private final JCheckBox chkServico = new JCheckBox("É serviço (NFS-e)");
    private final JComboBox<String> cbCodigo = new JComboBox<>(CODIGOS);
    private final JTextField txtNbs = new JTextField(9);
    private final JTextField txtMun = new JTextField(3);
    private final JTextField txtIss = new JTextField(4);

    public PainelServicoProduto(Color fundo, Font fonte) {
        super(new FlowLayout(FlowLayout.LEFT, 4, 0));
        setBackground(fundo);
        chkServico.setBackground(fundo);
        chkServico.setFont(fonte.deriveFont(Font.BOLD));
        chkServico.setToolTipText("Serviço sai na NFS-e (nota de serviço), não na NF-e / NFC-e");
        cbCodigo.setEditable(true);
        cbCodigo.setPrototypeDisplayValue("140601 - Instalação e montagem de aparelhos, máq.");
        cbCodigo.setToolTipText("<html>Código de tributação nacional da NFS-e: 6 números (item e subitem da LC 116 + desdobramento).<br>"
                + "Confira na tabela do Emissor Nacional / com o contador.</html>");
        txtNbs.setToolTipText("NBS - Nomenclatura Brasileira de Serviços (9 números, opcional)");
        txtMun.setToolTipText("Código de tributação municipal (3 números) - só se a prefeitura exigir");
        txtIss.setToolTipText("Alíquota do ISS (%) - informativa; no Simples Nacional o ISS é pago no DAS");
        add(chkServico);
        add(new JLabel(" Cód. tributação:"));
        add(cbCodigo);
        add(new JLabel(" NBS:"));
        add(txtNbs);
        add(new JLabel(" Mun.:"));
        add(txtMun);
        add(new JLabel(" ISS %:"));
        add(txtIss);
        chkServico.addActionListener(e -> habilitar());
        habilitar();
    }

    private void habilitar() {
        boolean s = chkServico.isSelected();
        cbCodigo.setEnabled(s);
        txtNbs.setEnabled(s);
        txtMun.setEnabled(s);
        txtIss.setEnabled(s);
    }

    public void limpar() {
        chkServico.setSelected(false);
        cbCodigo.setSelectedItem("");
        txtNbs.setText("");
        txtMun.setText("");
        txtIss.setText("");
        habilitar();
    }

    public void carregar(int controle) {
        try {
            String[] v = NfseRepository.lerServicoProduto(controle);
            chkServico.setSelected("1".equals(v[0]));
            String cod = v[1];
            Object item = cod;
            for (String c : CODIGOS) if (!cod.isEmpty() && c.startsWith(cod + " ")) item = c;
            cbCodigo.setSelectedItem(item);
            txtMun.setText(v[2]);
            txtNbs.setText(v[3]);
            txtIss.setText(v[4].replace('.', ','));
        } catch (Exception e) {
            limpar();
        }
        habilitar();
    }

    public boolean servico() { return chkServico.isSelected(); }

    private String codigo() {
        Object o = cbCodigo.getEditor().getItem();
        String t = o == null ? "" : o.toString().trim();
        if (t.length() >= 6 && t.substring(0, 6).matches("\\d{6}")) return t.substring(0, 6);
        return DpsXml.so(t);
    }

    /** Erro de digitacao (null = ok). */
    public String validar() {
        if (!chkServico.isSelected()) return null;
        String c = codigo();
        if (!c.isEmpty() && c.length() != 6) return "Código de tributação nacional: 6 números (ex.: 010701).";
        String nbs = DpsXml.so(txtNbs.getText());
        if (!nbs.isEmpty() && nbs.length() != 9) return "NBS: 9 números.";
        String mun = DpsXml.so(txtMun.getText());
        if (!mun.isEmpty() && mun.length() != 3) return "Código de tributação municipal: 3 números.";
        return null;
    }

    public void gravar(Connection c, int controle) throws Exception {
        BigDecimal iss = null;
        String t = txtIss.getText().trim().replace(',', '.');
        if (!t.isEmpty()) {
            try { iss = new BigDecimal(t); } catch (Exception ignorar) { }
        }
        NfseRepository.gravarServicoProduto(c, controle, chkServico.isSelected(), codigo(), DpsXml.so(txtMun.getText()),
                DpsXml.so(txtNbs.getText()), iss);
    }
}
