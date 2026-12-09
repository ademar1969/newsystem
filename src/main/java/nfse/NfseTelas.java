package nfse;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Telas da NFS-e no NewSystem: emissao a partir do pedido, DANFSe, consulta, cancelamento e configuracao. */
public final class NfseTelas {

    private NfseTelas() { }

    // ------------------------------------------------------------------ utilitarios de tela

    interface Tarefa<T> { T executar() throws Exception; }
    interface Retorno<T> { void ok(T valor); }

    /** Executa fora da tela (SwingWorker) e volta na tela com o resultado ou a mensagem de erro. */
    static <T> void segundoPlano(Component pai, String titulo, Tarefa<T> t, Retorno<T> ok) {
        Window w = janela(pai);
        if (w != null) w.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return t.executar(); }
            @Override protected void done() {
                if (w != null) w.setCursor(Cursor.getDefaultCursor());
                try {
                    ok.ok(get());
                } catch (Exception e) {
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(pai, titulo + ":\n" + (c.getMessage() == null ? c.toString() : c.getMessage()),
                            titulo, JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    static Window janela(Component c) {
        if (c == null) return null;
        return c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
    }

    static String reais(BigDecimal v) {
        return "R$ " + new DecimalFormat("#,##0.00", new DecimalFormatSymbols(new Locale("pt", "BR"))).format(v == null ? BigDecimal.ZERO : v);
    }

    static void abrir(Component pai, File f) {
        try {
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(pai, "Arquivo gravado em:\n" + f.getAbsolutePath(), "NFS-e", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static boolean confirma(Component pai, String msg) {
        return JOptionPane.showConfirmDialog(pai, msg, "NFS-e", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    // ------------------------------------------------------------------ emissao

    /** true se o pedido tem servico e ainda nao tem NFS-e valida. */
    public static boolean temServicoPendente(long idVenda) {
        try {
            if (NfseRepository.valorServicosDaVenda(idVenda).signum() <= 0) return false;
            return new NfseRepository().daVenda(idVenda) == null;
        } catch (Exception e) {
            return false;
        }
    }

    /** Depois da NFC-e / NF-e dos produtos: oferece a NFS-e dos servicos do mesmo pedido. */
    public static void oferecerAposNota(Component pai, long idVenda) {
        if (!temServicoPendente(idVenda)) return;
        BigDecimal v = NfseRepository.valorServicosDaVenda(idVenda);
        if (confirma(pai, "O pedido " + idVenda + " também tem SERVIÇOS (" + reais(v) + ").\n"
                + "Eles não entram na nota de produtos.\n\nEmitir a NFS-e (nota de serviço) agora?")) emitir(pai, idVenda);
    }

    /** Emite a NFS-e dos itens de servico do pedido finalizado. */
    public static void emitir(Component pai, long idVenda) {
        segundoPlano(pai, "NFS-e", () -> {
            Map<String, Object> cab = visao.VendaFinalizadaDAO.buscarCabecalho(idVenda);
            if (cab.isEmpty()) throw new Exception("Pedido " + idVenda + " não encontrado.");
            if (String.valueOf(cab.get("status")).toUpperCase().contains("CANCEL")) throw new Exception("O pedido " + idVenda + " está CANCELADO.");
            Nfse ja = new NfseRepository().daVenda(idVenda);
            if (ja != null) throw new Exception("O pedido " + idVenda + " já tem NFS-e " + (ja.autorizada() ? "nº " + ja.numeroNfse : "PENDENTE")
                    + ".\nVeja em Vendas > Consulta de Notas Fiscais (NF-e / NFC-e / NFS-e).");
            List<NfseRepository.ItemServico> itens = new NfseRepository().itensServicoDaVenda(idVenda);
            List<String> pend = new EmissorNfse().pendencias(idVenda, itens);
            BigDecimal total = BigDecimal.ZERO;
            for (NfseRepository.ItemServico it : itens) total = total.add(it.valorTotal);
            Object idc = cab.get("id_cliente");
            int idCliente = 0;
            try { idCliente = idc == null ? 0 : Integer.parseInt(String.valueOf(idc).trim()); } catch (Exception ignorar) { }
            return new Object[]{pend, total, itens.size(), idCliente, new NfseRepository().config()};
        }, r -> {
            @SuppressWarnings("unchecked") List<String> pend = (List<String>) r[0];
            if (!pend.isEmpty()) {
                JOptionPane.showMessageDialog(pai, "A NFS-e não pode ser emitida. Corrija:\n\n- " + String.join("\n- ", pend),
                        "NFS-e", JOptionPane.WARNING_MESSAGE);
                return;
            }
            ConfigNfse cf = (ConfigNfse) r[4];
            String amb = cf.producao() ? "Ambiente: PRODUÇÃO (nota com valor fiscal)" : "Ambiente: homologação (produção restrita, sem valor fiscal)";
            if (!confirma(pai, "Emitir a NFS-e (nota de SERVIÇO) do pedido " + idVenda + "?\n\n" + r[2] + " item(ns) de serviço  -  "
                    + reais((BigDecimal) r[1]) + "\nMunicípio: " + ConfigNfse.nomeMunicipio(cf.codMunicipio) + "  (Emissor Nacional)\n" + amb)) return;
            enviar(pai, idVenda, (Integer) r[3]);
        });
    }

    private static void enviar(Component pai, long idVenda, int idCliente) {
        Window w = janela(pai);
        JDialog prog = new JDialog(w, "NFS-e", Dialog.ModalityType.APPLICATION_MODAL);
        JProgressBar barra = new JProgressBar();
        barra.setIndeterminate(true);
        JPanel pp = new JPanel(new BorderLayout(8, 8));
        pp.setBorder(new EmptyBorder(16, 20, 16, 20));
        pp.add(new JLabel("Assinando e enviando a NFS-e para a Sefin Nacional, aguarde..."), BorderLayout.NORTH);
        pp.add(barra, BorderLayout.CENTER);
        prog.setContentPane(pp);
        prog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        prog.pack();
        prog.setLocationRelativeTo(w);
        new SwingWorker<List<Nfse>, Void>() {
            @Override protected List<Nfse> doInBackground() throws Exception {
                return new EmissorNfse().emitir(idVenda, idCliente, null);
            }
            @Override protected void done() {
                prog.dispose();
                try {
                    for (Nfse n : get()) resultado(pai, n);
                } catch (Exception e) {
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(pai, "NFS-e não emitida:\n" + (c.getMessage() == null ? c.toString() : c.getMessage()),
                            "NFS-e", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        prog.setVisible(true);
    }

    private static void resultado(Component pai, Nfse n) {
        if (n.autorizada()) {
            int op = JOptionPane.showOptionDialog(pai, "NFS-e AUTORIZADA\n\nNúmero: " + n.numeroNfse + "\nValor: " + reais(n.valor)
                            + "\nChave: " + n.chave, "NFS-e autorizada", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null,
                    new Object[]{"Abrir o DANFSe (PDF)", "Fechar"}, "Abrir o DANFSe (PDF)");
            if (op == 0) danfse(pai, n.id);
        } else if (Nfse.PENDENTE.equals(n.status)) {
            JOptionPane.showMessageDialog(pai, "NFS-e (DPS " + n.numeroDps + ") ficou PENDENTE:\n" + n.mensagem, "NFS-e", JOptionPane.WARNING_MESSAGE);
        } else {
            texto(pai, "NFS-e rejeitada", "NFS-e REJEITADA (DPS " + n.numeroDps + "):\n\n" + n.mensagem
                    + (n.mensagem.contains("E0160") ? "\n\nA situação no Simples Nacional (ME/EPP, MEI ou não optante) está diferente do cadastro "
                    + "da Receita. Corrija em Cadastros > Configuração da NFS-e > Situação no Simples e emita de novo "
                    + "(o número da DPS é reaproveitado)." : ""));
        }
    }

    static void texto(Component pai, String titulo, String t) {
        JTextArea a = new JTextArea(t, 14, 72);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        JOptionPane.showMessageDialog(pai, new JScrollPane(a), titulo, JOptionPane.PLAIN_MESSAGE);
    }

    // ------------------------------------------------------------------ documentos / consulta / cancelamento

    public static void danfse(Component pai, int id) {
        segundoPlano(pai, "DANFSe", () -> {
            Nfse n = new NfseRepository().carregar(id);
            byte[] pdf = new EmissorNfse().danfse(id);
            File f = new File(EmissorNfse.pasta(n.ambiente), "DANFSe-" + (n.numeroNfse.isEmpty() ? n.chave : n.numeroNfse)
                    + (Nfse.CANCELADA.equals(n.status) ? "-CANCELADA" : "") + ".pdf");
            Files.write(f.toPath(), pdf);
            return f;
        }, f -> abrir(pai, f));
    }

    public static void xml(Component pai, int id) {
        segundoPlano(pai, "XML da NFS-e", () -> {
            Nfse n = new NfseRepository().carregar(id);
            String x = n.xmlNfse.isEmpty() ? n.xmlDps : n.xmlNfse;
            if (x.isEmpty()) throw new Exception("Esta NFS-e não tem XML gravado.");
            File f = new File(EmissorNfse.pasta(n.ambiente), (n.xmlNfse.isEmpty() ? "DPS-" + n.idDps : "NFSe-" + n.chave) + ".xml");
            Files.write(f.toPath(), x.getBytes(StandardCharsets.UTF_8));
            return f;
        }, f -> abrir(pai, f.getParentFile()));
    }

    public static void consultar(Component pai, int id, Runnable depois) {
        segundoPlano(pai, "Consulta na Sefin Nacional", () -> new EmissorNfse().consultar(id), n -> {
            JOptionPane.showMessageDialog(pai, "NFS-e " + (n.numeroNfse.isEmpty() ? "(DPS " + n.numeroDps + ")" : "nº " + n.numeroNfse) + ": "
                    + n.status + (n.mensagem.isEmpty() ? "" : "\n" + n.mensagem), "NFS-e", JOptionPane.INFORMATION_MESSAGE);
            if (depois != null) depois.run();
        });
    }

    public static void retorno(Component pai, int id) {
        segundoPlano(pai, "NFS-e", () -> new NfseRepository().carregar(id), n -> texto(pai, "NFS-e " + n.numeroNfse,
                "Status: " + n.status + "\nMunicípio: " + ConfigNfse.nomeMunicipio(n.municipio)
                        + "\nDPS: série " + n.serie + " nº " + n.numeroDps + "  (" + n.idDps + ")\nNFS-e nº: " + n.numeroNfse
                        + "\nChave: " + n.chave + "\nCódigo de verificação: " + n.codVerificacao
                        + "\nTomador: " + n.tomadorNome + " " + DanfsePdf.doc(n.tomadorDoc) + "\nValor: " + reais(n.valor)
                        + "\nPedido: " + n.idVenda
                        + (Nfse.CANCELADA.equals(n.status) ? "\nCancelada em " + fmt(n.dataCancelamento) + ": " + n.motivoCancelamento : "")
                        + "\n\nServiço: " + n.descricao + "\n\nRetorno da Sefin Nacional:\n" + n.mensagem));
    }

    static String fmt(java.util.Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy HH:mm").format(d);
    }

    private static final String[][] MOTIVOS = {{"1", "Erro na emissão"}, {"2", "Serviço não prestado"}, {"9", "Outros"}};

    public static void cancelar(Component pai, int id, String numero, BigDecimal valor, Runnable depois) {
        JComboBox<String> cb = new JComboBox<>();
        for (String[] m : MOTIVOS) cb.addItem(m[0] + " - " + m[1]);
        JTextArea just = new JTextArea(3, 40);
        just.setLineWrap(true);
        just.setWrapStyleWord(true);
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.add(new JLabel("<html><b>Cancelar a NFS-e nº " + numero + " (" + reais(valor) + ")</b><br>"
                + "<font color='#BB0000'>O cancelamento é registrado na Sefin Nacional e não pode ser desfeito.</font></html>"), BorderLayout.NORTH);
        JPanel meio = new JPanel(new BorderLayout(4, 4));
        meio.add(cb, BorderLayout.NORTH);
        meio.add(new JScrollPane(just), BorderLayout.CENTER);
        meio.add(new JLabel("Justificativa (15 a 255 letras)"), BorderLayout.SOUTH);
        p.add(meio, BorderLayout.CENTER);
        while (true) {
            if (JOptionPane.showConfirmDialog(pai, p, "Cancelar NFS-e", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            if (just.getText().trim().length() >= 15) break;
            JOptionPane.showMessageDialog(pai, "Escreva a justificativa com pelo menos 15 letras.", "NFS-e", JOptionPane.WARNING_MESSAGE);
        }
        String cMotivo = MOTIVOS[cb.getSelectedIndex()][0];
        String j = just.getText().trim();
        segundoPlano(pai, "Cancelamento da NFS-e", () -> {
            new EmissorNfse().cancelar(id, cMotivo, j);
            return Boolean.TRUE;
        }, ok -> {
            JOptionPane.showMessageDialog(pai, "NFS-e nº " + numero + " CANCELADA.", "NFS-e", JOptionPane.INFORMATION_MESSAGE);
            if (depois != null) depois.run();
        });
    }

    // ------------------------------------------------------------------ configuracao

    public static void configurar(Component pai) {
        segundoPlano(pai, "Configuração da NFS-e", () -> {
            NfseRepository r = new NfseRepository();
            ConfigNfse cf = r.config();
            return new Object[]{cf, r.proximoNumero(cf.ambiente, cf.serie)};
        }, r -> dialogoConfig(pai, (ConfigNfse) r[0], (Long) r[1]));
    }

    private static void dialogoConfig(Component pai, ConfigNfse cf, long proximo) {
        JComboBox<String> cbMun = new JComboBox<>();
        int sel = 0;
        for (int i = 0; i < ConfigNfse.MUNICIPIOS.length; i++) {
            cbMun.addItem(ConfigNfse.MUNICIPIOS[i][1] + "  (" + ConfigNfse.MUNICIPIOS[i][0] + ")");
            if (ConfigNfse.MUNICIPIOS[i][0].equals(cf.codMunicipio)) sel = i;
        }
        cbMun.setSelectedIndex(sel);
        JComboBox<String> cbAmb = new JComboBox<>(new String[]{"2 - Homologação (produção restrita - teste)", "1 - PRODUÇÃO (com valor fiscal)"});
        cbAmb.setSelectedIndex(cf.producao() ? 1 : 0);
        JTextField txtIm = new JTextField(cf.im, 12);
        JTextField txtSerie = new JTextField(cf.serie, 6);
        JTextField txtProx = new JTextField(String.valueOf(proximo), 8);
        JComboBox<String> cbOp = new JComboBox<>(new String[]{"3 - ME / EPP do Simples Nacional", "2 - MEI", "1 - Não optante"});
        cbOp.setSelectedIndex("2".equals(cf.opSimpNac) ? 1 : "1".equals(cf.opSimpNac) ? 2 : 0);
        JComboBox<String> cbReg = new JComboBox<>(new String[]{"1 - Federais e ISS pelo Simples Nacional",
                "2 - Federais pelo SN e ISS fora do SN", "3 - Federais e ISS fora do SN"});
        int reg = 1;
        try { reg = Integer.parseInt(cf.regApTribSN); } catch (Exception ignorar) { }
        cbReg.setSelectedIndex(Math.max(0, Math.min(2, reg - 1)));
        JTextField txtTrib = new JTextField(cf.pTotTribSN == null ? "0" : cf.pTotTribSN.toPlainString().replace('.', ','), 6);
        JTextField txtCTrib = new JTextField(cf.cTribNacPadrao, 8);
        JTextField txtInfo = new JTextField(cf.infoCompl, 30);
        JComboBox<String> cbLeiaute = new JComboBox<>(new String[]{"Automático (recomendado)", "Leiaute 1.01 (produção)", "Leiaute produção restrita 20/10/2026"});
        cbLeiaute.setSelectedIndex("V101".equals(cf.leiaute) ? 1 : "PRODREST".equals(cf.leiaute) ? 2 : 0);

        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        Object[][] linhas = {
                {"Município:", cbMun}, {"Ambiente:", cbAmb}, {"Inscrição municipal:", txtIm}, {"Série da DPS:", txtSerie},
                {"Próxima DPS nº:", txtProx}, {"Situação no Simples:", cbOp}, {"Apuração (ME/EPP):", cbReg},
                {"Tributos aprox. %:", txtTrib}, {"Cód. trib. nacional padrão:", txtCTrib}, {"Texto no fim do serviço:", txtInfo},
                {"Leiaute da DPS:", cbLeiaute}};
        for (int i = 0; i < linhas.length; i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0;
            f.add(new JLabel((String) linhas[i][0]), c);
            c.gridx = 1;
            c.weightx = 1;
            f.add((Component) linhas[i][1], c);
        }
        c.gridy = linhas.length;
        c.gridx = 0;
        c.gridwidth = 2;
        f.add(new JLabel("<html><small>O certificado A1 e o CNPJ do prestador vêm da Configuração Fiscal do Emitente.<br>"
                + "Valinhos, Campinas e Vinhedo usam o Emissor Nacional para empresas do Simples Nacional.<br>"
                + "O código de tributação nacional (6 números, item da LC 116) fica no cadastro de cada serviço.</small></html>"), c);

        while (true) {
            if (JOptionPane.showConfirmDialog(pai, f, "Configuração da NFS-e", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            ConfigNfse n = new ConfigNfse();
            n.codMunicipio = ConfigNfse.MUNICIPIOS[cbMun.getSelectedIndex()][0];
            n.ambiente = cbAmb.getSelectedIndex() == 1 ? "1" : "2";
            n.im = txtIm.getText().trim();
            n.serie = DpsXml.so(txtSerie.getText());
            n.opSimpNac = cbOp.getSelectedIndex() == 1 ? "2" : cbOp.getSelectedIndex() == 2 ? "1" : "3";
            n.regApTribSN = String.valueOf(cbReg.getSelectedIndex() + 1);
            try {
                n.pTotTribSN = new BigDecimal(txtTrib.getText().trim().replace(".", "").replace(',', '.'));
            } catch (Exception e) {
                n.pTotTribSN = BigDecimal.ZERO;
            }
            n.cTribNacPadrao = DpsXml.so(txtCTrib.getText());
            n.infoCompl = txtInfo.getText().trim();
            n.leiaute = cbLeiaute.getSelectedIndex() == 1 ? "V101" : cbLeiaute.getSelectedIndex() == 2 ? "PRODREST" : "AUTO";
            String prox = DpsXml.so(txtProx.getText());
            StringBuilder e = new StringBuilder();
            if (n.serie.isEmpty() || n.serie.length() > 5 || Long.parseLong(n.serie) == 0) e.append("Série: de 1 a 99999.\n");
            if (!n.cTribNacPadrao.isEmpty() && n.cTribNacPadrao.length() != 6) e.append("Código de tributação nacional: 6 números.\n");
            if (prox.isEmpty() || prox.length() > 15 || Long.parseLong(prox) == 0) e.append("Próxima DPS: número a partir de 1.\n");
            if (e.length() > 0) {
                JOptionPane.showMessageDialog(pai, e.toString(), "NFS-e", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            if ("1".equals(n.ambiente) && !cf.producao() && !confirma(pai, "Passar a NFS-e para PRODUÇÃO?\nAs notas emitidas terão valor fiscal.")) continue;
            long numero = Long.parseLong(prox);
            segundoPlano(pai, "Configuração da NFS-e", () -> {
                NfseRepository r = new NfseRepository();
                r.gravarConfig(n);
                if (numero != r.proximoNumero(n.ambiente, n.serie)) r.definirProximo(n.ambiente, n.serie, numero);
                return r.proximoNumero(n.ambiente, n.serie);
            }, p -> JOptionPane.showMessageDialog(pai, "Configuração da NFS-e gravada (próxima DPS: " + p + ").", "NFS-e",
                    JOptionPane.INFORMATION_MESSAGE));
            return;
        }
    }
}
