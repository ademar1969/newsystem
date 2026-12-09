package orcamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.print.PageFormat;
import java.awt.print.Paper;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * ORÇAMENTO simples para impressora térmica 80 mm (48 colunas).
 * Mostra a prévia e imprime pela impressora escolhida (padrão do Windows já vem marcada).
 */
public class OrcamentoCupom80 {

    public static final int COLUNAS = 48;

    /** Monta as linhas do cupom. */
    public static List<String> linhas(Orcamento o, OrcamentoPdf.Empresa e) {
        List<String> l = new ArrayList<>();
        String sep = repetir('-', COLUNAS);
        centro(l, e.nome());
        if (!e.razao.isEmpty() && !e.razao.equalsIgnoreCase(e.fantasia)) centro(l, e.razao);
        String docs = OrcamentoPdf.juntar("  ", e.cnpj.isEmpty() ? "" : "CNPJ: " + e.cnpj, e.ie.isEmpty() ? "" : "IE: " + e.ie);
        if (!docs.isEmpty()) centro(l, docs);
        String end = OrcamentoPdf.juntar(" - ", e.endereco, e.bairro);
        for (String s : quebrar(end, COLUNAS)) centro(l, s);
        String cid = OrcamentoPdf.juntar(" - ", OrcamentoPdf.juntar("/", e.cidade, e.uf), e.cep.isEmpty() ? "" : "CEP " + e.cep);
        if (!cid.isEmpty()) centro(l, cid);
        if (!e.telefone.isEmpty()) centro(l, "Fone: " + e.telefone);
        l.add(sep);
        centro(l, "ORCAMENTO N. " + o.id);
        centro(l, "DOCUMENTO SEM VALOR FISCAL");
        l.add(sep);
        l.add("Data: " + OrcamentoPdf.DATA_HORA.format(o.data != null ? o.data : new Date()));
        l.add("Valido ate: " + (o.validade != null ? OrcamentoPdf.DATA.format(o.validade) : "-"));
        for (String s : quebrar("Cliente: " + (o.clienteId.isEmpty() ? "" : o.clienteId + " - ") + o.clienteNome, COLUNAS)) l.add(s);
        if (!o.clienteTelefone.isEmpty()) l.add("Telefone: " + o.clienteTelefone);
        if (!o.clienteEmail.isEmpty()) for (String s : quebrar("E-mail: " + o.clienteEmail.toLowerCase(), COLUNAS)) l.add(s);
        if (!o.usuario.isEmpty()) l.add("Atendente: " + o.usuario);
        l.add(sep);
        l.add("ITEM CODIGO DESCRICAO");
        l.add(direita("QTD x VL.UNIT     VL.TOTAL", COLUNAS));
        l.add(sep);
        int n = 1;
        double qtdTotal = 0;
        for (Orcamento.Item it : o.itens) {
            String cod = it.codigoProduto.isEmpty() ? String.valueOf(it.controle) : it.codigoProduto;
            List<String> desc = quebrar(String.format("%03d", n++) + " " + cod + " " + it.descricao, COLUNAS);
            l.addAll(desc);
            String valores = OrcamentoPdf.QTD.format(it.quantidade) + " " + it.unidade + " x "
                    + dinheiro(it.precoUnitario) + "   " + dinheiro(it.total());
            l.add(direita(valores, COLUNAS));
            qtdTotal += it.quantidade;
        }
        l.add(sep);
        l.add(esqDir("QTD. TOTAL DE ITENS", String.valueOf(o.itens.size()), COLUNAS));
        l.add(esqDir("QTD. DE UNIDADES", OrcamentoPdf.QTD.format(qtdTotal), COLUNAS));
        l.add(esqDir("VALOR TOTAL R$", dinheiro(o.total()), COLUNAS));
        l.add(sep);
        if (o.observacoes != null && !o.observacoes.trim().isEmpty()) {
            l.add("OBS:");
            for (String s : quebrar(o.observacoes.trim(), COLUNAS)) l.add(s);
            l.add(sep);
        }
        for (String s : quebrar("Orcamento valido ate " + (o.validade != null ? OrcamentoPdf.DATA.format(o.validade) : "-")
                + ". Nao reserva mercadoria; estoque confirmado no fechamento.", COLUNAS)) l.add(s);
        l.add(sep);
        centro(l, "Obrigado pela preferencia!");
        l.add("");
        l.add("");
        return l;
    }

    /** Janela de prévia com os botões Imprimir / Fechar. */
    public static void mostrarPrevia(Component pai, Orcamento o, OrcamentoPdf.Empresa e) {
        List<String> linhas = linhas(o, e);
        JTextArea area = new JTextArea(String.join("\n", linhas));
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        area.setEditable(false);
        area.setBorder(new EmptyBorder(10, 10, 10, 10));
        area.setCaretPosition(0);
        JScrollPane sp = new JScrollPane(area);
        sp.setPreferredSize(new Dimension(500, 620));

        Window dono = pai == null ? null : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(dono, "Orçamento " + o.id + " - Prévia 80 mm", Dialog.ModalityType.APPLICATION_MODAL);
        JButton imprimir = new JButton("Imprimir");
        JButton fechar = new JButton("Fechar");
        JButton termicaDireta = new JButton("Térmica direta");
        termicaDireta.setToolTipText("Imprime direto na impressora térmica (ESC/POS), sem o diálogo do Windows");
        termicaDireta.addActionListener(ev -> {
            if (termica.ImpressoraTermica.imprimirLinhas(d, linhas, "Orçamento " + o.id)) d.dispose();
        });
        imprimir.addActionListener(ev -> {
            try {
                if (imprimir(linhas, "Orcamento " + o.id)) d.dispose();
            } catch (PrinterException ex) {
                JOptionPane.showMessageDialog(d, "Erro ao imprimir:\n" + ex.getMessage(), "Impressão",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
        fechar.addActionListener(ev -> d.dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.CENTER));
        botoes.add(imprimir);
        botoes.add(termicaDireta);
        botoes.add(fechar);
        d.getContentPane().add(sp, BorderLayout.CENTER);
        d.getContentPane().add(botoes, BorderLayout.SOUTH);
        d.getRootPane().setDefaultButton(imprimir);
        d.getRootPane().registerKeyboardAction(ev -> d.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.pack();
        d.setLocationRelativeTo(pai);
        d.setVisible(true);
    }

    /** Imprime em papel de 80 mm (a impressora padrão já vem selecionada no diálogo). */
    public static boolean imprimir(List<String> linhas, String nomeTrabalho) throws PrinterException {
        final float largura = 80f / 25.4f * 72f;       // 80 mm em pontos
        final float margem = 4f / 25.4f * 72f;         // 4 mm
        final float fonte = 7.0f;                      // 48 colunas em ~72 mm
        final float entreLinhas = fonte * 1.22f;
        float altura = Math.max(200f, linhas.size() * entreLinhas + 2 * margem + 20);

        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName(nomeTrabalho);
        PageFormat pf = job.defaultPage();
        Paper papel = new Paper();
        papel.setSize(largura, altura);
        papel.setImageableArea(margem, margem, largura - 2 * margem, altura - 2 * margem);
        pf.setPaper(papel);
        pf.setOrientation(PageFormat.PORTRAIT);

        job.setPrintable((Graphics g, PageFormat f, int pagina) -> {
            if (pagina > 0) return Printable.NO_SUCH_PAGE;
            Graphics2D g2 = (Graphics2D) g;
            g2.translate(f.getImageableX(), f.getImageableY());
            g2.setColor(Color.BLACK);
            g2.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 1).deriveFont(fonte));
            float yy = fonte;
            for (String s : linhas) {
                g2.drawString(s, 0, yy);
                yy += entreLinhas;
            }
            return Printable.PAGE_EXISTS;
        }, pf);

        if (!job.printDialog()) return false;
        job.print();
        return true;
    }

    // ------------------------------------------------------------------ texto
    private static String semAcento(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    private static void centro(List<String> l, String s) {
        s = semAcento(s);
        if (s.length() > COLUNAS) {
            for (String p : quebrar(s, COLUNAS)) centro(l, p);
            return;
        }
        int esp = (COLUNAS - s.length()) / 2;
        l.add(repetir(' ', esp) + s);
    }

    private static String direita(String s, int col) {
        s = semAcento(s);
        return s.length() >= col ? s : repetir(' ', col - s.length()) + s;
    }

    private static String esqDir(String esq, String dir, int col) {
        esq = semAcento(esq);
        dir = semAcento(dir);
        int esp = Math.max(1, col - esq.length() - dir.length());
        return esq + repetir(' ', esp) + dir;
    }

    private static List<String> quebrar(String s, int col) {
        List<String> r = new ArrayList<>();
        s = semAcento(s);
        if (s.isEmpty()) return r;
        StringBuilder linha = new StringBuilder();
        for (String p : s.split(" ")) {
            while (p.length() > col) { // palavra maior que a linha
                if (linha.length() > 0) { r.add(linha.toString()); linha.setLength(0); }
                r.add(p.substring(0, col));
                p = p.substring(col);
            }
            if (linha.length() == 0) linha.append(p);
            else if (linha.length() + 1 + p.length() <= col) linha.append(' ').append(p);
            else { r.add(linha.toString()); linha.setLength(0); linha.append(p); }
        }
        if (linha.length() > 0) r.add(linha.toString());
        return r;
    }

    private static String dinheiro(double v) {
        return String.format(new java.util.Locale("pt", "BR"), "%,.2f", v);
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }
}
