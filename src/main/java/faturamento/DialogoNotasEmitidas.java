package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Notas emitidas / marcacoes do Modulo Faturamento: DANFE, conferencia de notas sem resposta, desfazer marcacao. */
class DialogoNotasEmitidas extends JDialog {

    private final FaturamentoRepository repo = new FaturamentoRepository();
    private final EmissorFaturamentoService emissor;
    private final String usuario;
    private final int idCliente;
    private final DefaultTableModel modelo = new DefaultTableModel(
            new String[]{"Nº NF-e", "Data", "Cliente", "Pedidos", "Total (R$)", "Situação", "Usuário", "Motivo / Chave"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);
    private List<FaturamentoRepository.NotaEmitida> notas = new ArrayList<>();
    private boolean alterou = false;

    DialogoNotasEmitidas(Window pai, int idCliente, EmissorFaturamentoService emissor, String usuario) {
        super(pai, "Notas emitidas pelo Faturamento", ModalityType.APPLICATION_MODAL);
        this.emissor = emissor;
        this.usuario = usuario;
        this.idCliente = idCliente;

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(10, 10, 10, 10));
        JLabel topo = UiFat.rotuloForte(idCliente > 0 ? "Notas do cliente selecionado (últimas 300)" : "Últimas 300 notas / marcações", 14, UiFat.AZUL_ESCURO);
        JPanel norte = new JPanel(new BorderLayout());
        norte.add(topo, BorderLayout.WEST);
        JPanel busca = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JTextField txtBusca = new JTextField(10);
        txtBusca.setToolTipText("Número da nota, chave ou nome do cliente");
        JButton bBusca = UiFat.botaoLeve("Localizar");
        busca.add(new JLabel("Localizar nº / chave / cliente:"));
        busca.add(txtBusca);
        busca.add(bBusca);
        norte.add(busca, BorderLayout.EAST);
        raiz.add(norte, BorderLayout.NORTH);
        bBusca.addActionListener(e -> localizar(txtBusca.getText()));
        txtBusca.addActionListener(e -> localizar(txtBusca.getText()));

        UiFat.estilizar(tabela);
        tabela.setAutoCreateRowSorter(false);
        UiFat.larguras(tabela, 70, 120, 220, 140, 90, 130, 90, 360);
        tabela.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                if (!sel && r < notas.size()) {
                    String st = notas.get(r).status;
                    comp.setBackground("AUTORIZADA".equals(st) ? new Color(227, 246, 232)
                            : "REJEITADA".equals(st) || "DESCARTADA".equals(st) || "DESFEITA".equals(st) ? UiFat.LINHA_BLOQUEADA
                            : "MANUAL".equals(st) ? Color.WHITE : UiFat.LINHA_AVISO);
                }
                return comp;
            }
        });
        raiz.add(new JScrollPane(tabela), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton bDanfe = UiFat.botao("Abrir DANFE", UiFat.AZUL);
        JButton bBaixar = UiFat.botaoLeve("Baixar DANFE de novo");
        JButton bLiberar = UiFat.botaoLeve("Conferido: NÃO autorizada (liberar pedidos)");
        JButton bDesfazer = UiFat.botaoLeve("Desfazer marcação manual");
        JButton bFechar = UiFat.botaoLeve("Fechar");
        JButton bEmail = email.EnvioEmail.botao(this::documentoEmail);
        rodape.add(bDanfe);
        rodape.add(bEmail);
        rodape.add(bBaixar);
        rodape.add(bLiberar);
        rodape.add(bDesfazer);
        rodape.add(bFechar);
        raiz.add(rodape, BorderLayout.SOUTH);

        bDanfe.addActionListener(e -> abrirDanfe(false));
        bBaixar.addActionListener(e -> abrirDanfe(true));
        bLiberar.addActionListener(e -> liberar());
        bDesfazer.addActionListener(e -> desfazer());
        bFechar.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setContentPane(raiz);
        setSize(1200, 520);
        setLocationRelativeTo(pai);
        carregar();
    }

    private void carregar() {
        try {
            notas = repo.listarNotas(idCliente, 300);
            modelo.setRowCount(0);
            for (FaturamentoRepository.NotaEmitida n : notas) {
                String num = "MANUAL".equals(n.tipo) ? "—" : String.valueOf(n.numero);
                String sit = "MANUAL".equals(n.tipo) ? ("MANUAL".equals(n.status) ? "Marcado como faturado" : n.status) : n.status;
                if ("NFCE".equals(n.tipo)) sit = "NFC-e " + n.status;
                else if ("NFE_CAIXA".equals(n.tipo)) sit = "NF-e caixa " + n.status;
                modelo.addRow(new Object[]{num, UiFat.data(n.data), n.cliente, n.pedidos, UiFat.moeda(n.total), sit, n.usuario,
                        "AUTORIZADA".equals(n.status) ? n.chave : n.motivo});
            }
        } catch (Exception e) {
            UiFat.erro(this, "Notas emitidas", e);
        }
    }

    /** Seleciona e rola ate a proxima linha que tem o numero (exato), a chave ou o cliente procurado. */
    private void localizar(String texto) {
        String t = texto == null ? "" : texto.trim().toUpperCase();
        if (t.isEmpty() || notas.isEmpty()) return;
        int ini = tabela.getSelectedRow() + 1;
        for (int k = 0; k < notas.size(); k++) {
            int r = (ini + k) % notas.size();
            FaturamentoRepository.NotaEmitida n = notas.get(r);
            boolean achou = t.matches("\\d{1,9}") ? String.valueOf(n.numero).equals(t) || n.chave.contains(t)
                    : n.cliente.toUpperCase().contains(t) || n.chave.contains(t);
            if (achou) {
                tabela.setRowSelectionInterval(r, r);
                tabela.scrollRectToVisible(tabela.getCellRect(r, 0, true));
                return;
            }
        }
        JOptionPane.showMessageDialog(this, "Nada encontrado para \"" + texto.trim() + "\" nas notas listadas.",
                "Localizar", JOptionPane.INFORMATION_MESSAGE);
    }

    private FaturamentoRepository.NotaEmitida selecionada() {
        int r = tabela.getSelectedRow();
        if (r < 0 || r >= notas.size()) {
            JOptionPane.showMessageDialog(this, "Selecione uma linha.", "Notas", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        return notas.get(r);
    }

    /** Botao "Enviar por e-mail": DANFE (PDF) + XML da nota selecionada, com o e-mail do cliente da nota. */
    private email.EnvioEmail.Documento documentoEmail() {
        FaturamentoRepository.NotaEmitida n = selecionada();
        if (n == null) return null;
        if (n.idFat <= 0) {
            JOptionPane.showMessageDialog(this, "Nota emitida no caixa: envie pela tela de reimpressão da NFC-e / NF-e do caixa.", "E-mail", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        if (!"AUTORIZADA".equals(n.status) || n.chave.length() != 44) {
            JOptionPane.showMessageDialog(this, "Somente notas autorizadas podem ser enviadas.", "E-mail", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        File pdf = !n.caminhoPdf.isEmpty() && new File(n.caminhoPdf).isFile() ? new File(n.caminhoPdf) : null;
        if (pdf == null) {
            try {
                pdf = emissor.baixarDanfe(n.chave);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "DANFE não disponível (" + e.getMessage() + ").\nO e-mail seguirá só com o XML, se existir.",
                        "E-mail", JOptionPane.WARNING_MESSAGE);
            }
        }
        return email.EnvioEmail.documento(email.ConfigEmail.Tipo.NFE, String.valueOf(n.numero))
                .cliente(n.idCliente, n.cliente, null)
                .campo("chave", n.chave)
                .anexo(pdf)
                .anexo(emissor.xmlDaNota(n.chave));
    }

    private void abrirDanfe(boolean baixar) {
        FaturamentoRepository.NotaEmitida n = selecionada();
        if (n == null) return;
        if (("NFCE".equals(n.tipo) || "NFE_CAIXA".equals(n.tipo))
                && (n.caminhoPdf.isEmpty() || !new File(n.caminhoPdf).exists())) {
            JOptionPane.showMessageDialog(this, "Esta nota foi emitida no caixa e o PDF não está registrado.\n"
                    + "Use a tela de reimpressão da NFC-e / NF-e do caixa.", "DANFE", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!"AUTORIZADA".equals(n.status) || n.chave.length() != 44) {
            JOptionPane.showMessageDialog(this, "Somente notas autorizadas têm DANFE.", "DANFE", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!baixar && !n.caminhoPdf.isEmpty() && new File(n.caminhoPdf).exists()) {
            UiFat.abrirArquivo(this, new File(n.caminhoPdf));
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<File, Void>() {
            @Override protected File doInBackground() throws Exception { return emissor.baixarDanfe(n.chave); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try { UiFat.abrirArquivo(DialogoNotasEmitidas.this, get()); }
                catch (Exception ex) { UiFat.erro(DialogoNotasEmitidas.this, "DANFE", ex.getCause() != null ? ex.getCause() : ex); }
            }
        }.execute();
    }

    private void liberar() {
        FaturamentoRepository.NotaEmitida n = selecionada();
        if (n == null) return;
        if (n.idFat <= 0) {
            JOptionPane.showMessageDialog(this, "Nota emitida no caixa: não faz parte do Faturamento.", "Liberar", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!("PENDENTE".equals(n.status) || "SEM_RESPOSTA".equals(n.status) || "VERIFICAR".equals(n.status))) {
            JOptionPane.showMessageDialog(this, "Use esta opção só para notas PENDENTE / SEM RESPOSTA / VERIFICAR.", "Liberar",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int op = JOptionPane.showConfirmDialog(this,
                "Você conferiu no portal da NF-e (consulta pela chave) que a NF-e " + n.numero + " NÃO foi autorizada?\n\n"
                        + "Os pedidos " + n.pedidos + " voltarão para a lista de em aberto.\n"
                        + "Se a nota estiver autorizada no painel, NÃO confirme.",
                "Liberar pedidos", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (op != JOptionPane.YES_OPTION) return;
        try {
            repo.liberarNotaNaoAutorizada(n.idFat, usuario);
            alterou = true;
            carregar();
        } catch (Exception e) {
            UiFat.erro(this, "Liberar", e);
        }
    }

    private void desfazer() {
        FaturamentoRepository.NotaEmitida n = selecionada();
        if (n == null) return;
        if (!"MANUAL".equals(n.tipo) || !"MANUAL".equals(n.status)) {
            JOptionPane.showMessageDialog(this, "Selecione uma marcação manual ativa.", "Desfazer", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "Desfazer a marcação dos pedidos " + n.pedidos + "?", "Desfazer",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            repo.desfazerMarcacaoManual(n.idFat, usuario);
            alterou = true;
            carregar();
        } catch (Exception e) {
            UiFat.erro(this, "Desfazer", e);
        }
    }

    /** Retorna true se algo mudou (a tela principal pesquisa de novo). */
    static boolean mostrar(Component pai, int idCliente, EmissorFaturamentoService emissor, String usuario) {
        DialogoNotasEmitidas d = new DialogoNotasEmitidas(SwingUtilities.getWindowAncestor(pai), idCliente, emissor, usuario);
        d.setVisible(true);
        return d.alterou;
    }
}
