package visao;

import javax.swing.*;
import java.awt.*;
import java.io.File;

/**
 * Depois que a NFC-e e autorizada pergunta como imprimir o cupom:
 *   Térmica (80mm) | A4 | Não imprimir
 * Usado pela tela de Recebimento (F9) e pela emissão a partir de Pedidos Finalizados.
 * O cupom pode ser reimpresso depois em Vendas > Reimprimir NFC-e.
 */
public final class ImpressaoNfceAutorizada {

    private ImpressaoNfceAutorizada() { }

    public static void perguntarEImprimir(Component parent, fiscal.EmissorNfceService.Resultado r) {
        Object[] op = {"Térmica (80mm)", "A4", "Não imprimir"};
        int esc = JOptionPane.showOptionDialog(parent,
                "NFC-e nº " + r.numero + " autorizada.\nComo deseja imprimir o cupom?",
                "Imprimir NFC-e", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
        if (esc == 0) imprimirTermica(parent, r);
        else if (esc == 1) imprimirA4(parent, r);
        // Não imprimir / fechar: nada (reimprime em Vendas > Reimprimir NFC-e)
    }

    /** Térmica: ESC/POS direto na impressora; sem isso, o PDF de 80 mm (abre ou imprime, conforme IMPRESSAO_NFCE). */
    public static void imprimirTermica(Component parent, fiscal.EmissorNfceService.Resultado r) {
        boolean escPos = "ESCPOS".equals(fiscal.ConfigFiscal.IMPRESSAO_NFCE)
                || (r.pdf == null && !fiscal.ConfigFiscal.IMPRESSORA_NFCE.isEmpty());
        if (r.cupom != null && escPos) {
            try {
                fiscal.DanfeNfceEscPos.imprimir(r.cupom);
                return;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(parent, "Nota autorizada, mas não foi possível imprimir na térmica:\n"
                        + ex.getMessage() + "\n\nO cupom pode ser reimpresso em Vendas > Reimprimir NFC-e.",
                        "Impressão", JOptionPane.WARNING_MESSAGE);
                if (r.pdf == null) return;
            }
        }
        if (r.pdf == null) {
            semPdf(parent, r);
            return;
        }
        abrirOuImprimir(parent, r.pdf, fiscal.ConfigFiscal.IMPRESSAO_NFCE);
    }

    /** A4: gera o DANFCE em folha A4 e abre ou imprime (conforme IMPRESSAO_NFE, a mesma da NF-e A4). */
    public static void imprimirA4(Component parent, fiscal.EmissorNfceService.Resultado r) {
        if (r.cupom == null) {
            // sem os dados do cupom nao da para montar o A4: usa o PDF que existir
            if (r.pdf != null) abrirOuImprimir(parent, r.pdf, fiscal.ConfigFiscal.IMPRESSAO_NFE);
            else semPdf(parent, r);
            return;
        }
        try {
            if (parent != null) parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            File pasta = r.pdf != null ? r.pdf.getParentFile()
                    : java.nio.file.Paths.get(fiscal.ConfigFiscal.PASTA_NFCE, fiscal.ConfigFiscal.CNPJ_EMITENTE).toFile();
            if (!pasta.isDirectory()) pasta.mkdirs();
            File a4 = fiscal.DanfcePdf.gerarA4(r.cupom, new File(pasta, "DANFE_NFCE_" + r.chave + "_A4.pdf"));
            abrirOuImprimir(parent, a4, fiscal.ConfigFiscal.IMPRESSAO_NFE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent, "Nota autorizada, mas não foi possível gerar o cupom em A4:\n"
                    + ex.getMessage() + "\n\nO cupom pode ser reimpresso em Vendas > Reimprimir NFC-e.",
                    "Impressão A4", JOptionPane.WARNING_MESSAGE);
        } finally {
            if (parent != null) parent.setCursor(Cursor.getDefaultCursor());
        }
    }

    /** IMPRIMIR = manda para a impressora padrão; senão (ou se falhar) abre o PDF. */
    private static void abrirOuImprimir(Component parent, File pdf, String modo) {
        try {
            Desktop d = Desktop.getDesktop();
            if ("IMPRIMIR".equals(modo) && d.isSupported(Desktop.Action.PRINT)) {
                try {
                    d.print(pdf);
                    return;
                } catch (Exception semLeitor) {
                    System.err.println("[NFC-e] Impressão direta falhou, abrindo o PDF: " + semLeitor);
                }
            }
            d.open(pdf);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent, "Nota autorizada, mas não foi possível abrir o PDF:\n" + pdf.getAbsolutePath());
        }
    }

    private static void semPdf(Component parent, fiscal.EmissorNfceService.Resultado r) {
        java.io.File log = java.nio.file.Paths.get(fiscal.ConfigFiscal.PASTA_NFCE,
                fiscal.ConfigFiscal.CNPJ_EMITENTE, "DANFE_NFCE_" + r.chave + "_pdf.log").toFile();
        JOptionPane.showMessageDialog(parent,
                "Nota autorizada, mas não foi possível gerar o PDF do DANFCE.\nChave: " + r.chave
                        + "\n\nDetalhes em:\n" + log.getAbsolutePath()
                        + (log.exists() ? "" : "\n(arquivo de log não encontrado)")
                        + "\n\nReimprima depois em Vendas > Reimprimir NFC-e.",
                "NFC-e", JOptionPane.WARNING_MESSAGE);
    }
}
