package visao;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.Map;

/**
 * Janela "Qual documento deseja emitir?" usada ao encerrar o pedido
 * e também no painel de Pedidos Finalizados.
 */
public class EscolhaDocumentoVenda {

    public static final String OP_NFCE = "Cupom NFC-e";
    public static final String OP_NFE = "NF-e";
    public static final String OP_PEDIDO = "Pedido (sem valor fiscal)";
    public static final String OP_NENHUM = "Nenhum";
    /** 1.13.0: nota de servico (itens marcados "E servico" no cadastro). */
    public static final String OP_NFSE = "NFS-e (serviço)";

    public static void perguntarEEmitir(Component parent, long idVenda) {
        // Pedido que JÁ TEM cupom / nota autorizado: abre o documento (não pergunta de novo)
        DocumentoFiscalPedido doc = DocumentoFiscalPedido.localizar(idVenda);
        boolean servicoPendente = nfse.NfseTelas.temServicoPendente(idVenda);
        if (doc != null) {
            // 1.13.0: nota dos produtos ja emitida e ainda falta a NFS-e dos servicos
            if (servicoPendente && JOptionPane.showConfirmDialog(parent, "O pedido " + idVenda + " já tem a nota dos produtos, mas os SERVIÇOS\n"
                    + "ainda não têm NFS-e.\n\nEmitir a NFS-e agora?\n(Não = abrir o documento já emitido)", "NFS-e",
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
                nfse.NfseTelas.emitir(parent, idVenda);
                return;
            }
            abrirDocumentoExistente(parent, idVenda, doc);
            return;
        }

        Object[] opcoes = servicoPendente ? new Object[]{OP_NFCE, OP_NFE, OP_NFSE, OP_PEDIDO, OP_NENHUM}
                : new Object[]{OP_NFCE, OP_NFE, OP_PEDIDO, OP_NENHUM};
        int r = JOptionPane.showOptionDialog(parent,
                "Pedido N. " + idVenda + "\nQual documento deseja emitir?",
                "Emitir Documento",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, opcoes, OP_NENHUM); // padrão: Nenhum (não emite nada sem querer)

        String escolha = r >= 0 && r < opcoes.length ? String.valueOf(opcoes[r]) : OP_NENHUM;
        if (!OP_NENHUM.equals(escolha)) emitir(parent, idVenda, escolha);
        // Nenhum / fechar: não faz nada; pode imprimir depois pelo painel
    }

    /**
     * true só se o fiscal.properties tiver um programa externo / procedure para o documento
     * (nfce.comando, nfce.procedure, nfe.comando ou nfe.procedure). Sem isso, usa o emissor do sistema.
     */
    private static boolean integracaoExternaConfigurada(String prefixo) {
        try {
            ConfiguracaoFiscal.recarregar();
            return !ConfiguracaoFiscal.get(prefixo + ".comando", "").isEmpty()
                    || !ConfiguracaoFiscal.get(prefixo + ".procedure", "").isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    public static void emitir(Component parent, long idVenda, String opcao) {
        // Pedido cancelado (Modulo Cancelamento): nao emite nota nem cupom
        if ((OP_NFCE.equals(opcao) || OP_NFE.equals(opcao))
                && cancelamento.CancelamentoRepository.estaCancelado(idVenda)) {
            JOptionPane.showMessageDialog(parent, "O pedido " + idVenda + " está CANCELADO.\n"
                    + "Não é possível emitir NFC-e / NF-e para ele.", "Pedido cancelado", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if ((OP_NFCE.equals(opcao) || OP_NFE.equals(opcao)) && devolucao.DevolucaoRepository.ehPedidoDeTroca(idVenda)) {
            JOptionPane.showMessageDialog(parent, "O pedido " + idVenda + " é de PRODUTO EM TROCA (crédito de devolução).\n"
                    + "Não emite NFC-e / NF-e: o imposto já foi recolhido na venda original.\n"
                    + "Use apenas o Pedido (sem valor fiscal).", "Produto em troca", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (OP_NFSE.equals(opcao)) {
            nfse.NfseTelas.emitir(parent, idVenda);
            return;
        }
        // 1.13.0: pedido so de servicos nao tem NFC-e / NF-e
        if ((OP_NFCE.equals(opcao) || OP_NFE.equals(opcao)) && soServicos(idVenda)) {
            if (JOptionPane.showConfirmDialog(parent, "O pedido " + idVenda + " só tem SERVIÇOS: não sai em NFC-e / NF-e.\n\n"
                    + "Emitir a NFS-e (nota de serviço)?", "NFS-e", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
                nfse.NfseTelas.emitir(parent, idVenda);
            }
            return;
        }
        if (OP_NFCE.equals(opcao)) {
            if (integracaoExternaConfigurada("nfce")) {
                IntegracaoFiscal.emitir(parent, IntegracaoFiscal.TipoDocumento.NFCE, idVenda);
            } else {
                // Mesmo emissor da tela de Recebimento (F9): SEFAZ direto, numeração e impressão do sistema
                EmissaoPedidoFinalizado.emitir(parent, idVenda, false);
            }
        } else if (OP_NFE.equals(opcao)) {
            if (integracaoExternaConfigurada("nfe")) {
                IntegracaoFiscal.emitir(parent, IntegracaoFiscal.TipoDocumento.NFE, idVenda);
            } else {
                // F10: abre o módulo de Nota Fiscal já com o pedido (igual ao F10 do fechamento da venda)
                faturamento.ModuloFaturamento.abrirComPedido(parent, usuarioLogado(), idVenda);
            }
        } else if (OP_PEDIDO.equals(opcao)) {
            imprimirPedido(parent, idVenda);
        }
    }

    // =====================================================================
    // F11 - PEDIDO: térmica, A4 (PDF) ou e-mail
    // =====================================================================
    public static void imprimirPedido(Component parent, long idVenda) {
        Object[] op = {"Térmica (80mm)", "A4 (PDF)", "✉  E-mail", "Fechar"};
        int r = JOptionPane.showOptionDialog(parent, "Pedido N. " + idVenda + " (sem valor fiscal)\nComo deseja emitir?",
                "Pedido " + idVenda, JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
        if (r == 0) {
            ImpressaoPedido.imprimirNaTermica(parent, idVenda);
        } else if (r == 1) {
            File pdf = pdfPedido(parent, idVenda);
            if (pdf != null) abrirArquivo(parent, pdf);
        } else if (r == 2) {
            File pdf = pdfPedido(parent, idVenda);
            if (pdf == null) return;
            Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
            Object idCli = cab.get("id_cliente");
            email.EnvioEmail.abrir(parent, email.EnvioEmail.documento(email.ConfigEmail.Tipo.PEDIDO, String.valueOf(idVenda))
                    .cliente(idCli, texto(cab.get("nome_cliente")), email.EnvioEmail.emailDoCliente(String.valueOf(idCli)))
                    .campo("valor", moeda(cab.get("valor_total")))
                    .anexo(pdf));
        }
    }

    /** Pedido A4 em PDF (mesmo modelo do menu Pedido A4 / Ordem de entrega). */
    private static File pdfPedido(Component parent, long idVenda) {
        try {
            if (parent != null) parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            PedidoA4.Pedido p = PedidoA4.carregar(idVenda);
            p.emitidoPor = usuarioLogado();
            return PedidoA4.gerarPdf(p, new File(PedidoA4.pastaPdf(), "PEDIDO_" + idVenda + ".pdf"));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "Não foi possível gerar o PDF do pedido " + idVenda + ":\n" + e.getMessage(),
                    "Pedido A4", JOptionPane.ERROR_MESSAGE);
            return null;
        } finally {
            if (parent != null) parent.setCursor(Cursor.getDefaultCursor());
        }
    }

    // =====================================================================
    // Pedido que já tem cupom / nota: abre o documento
    // =====================================================================
    private static void abrirDocumentoExistente(Component parent, long idVenda, DocumentoFiscalPedido d) {
        abrirDocumento(parent, idVenda, d);
    }

    /**
     * Abre o documento já emitido do pedido:
     *  - NF-e: abre o DANFE e oferece o e-mail;
     *  - NFC-e: abre o cupom (PDF) e oferece imprimir na térmica ou enviar por e-mail.
     *    Se o PDF / XML não estiver neste computador, oferece a 2ª via na térmica (vem do banco).
     */
    public static void abrirDocumento(Component parent, long idVenda, DocumentoFiscalPedido d) {
        if (d.nfce()) {
            File pdf = null;
            try { pdf = d.pdf(); } catch (Exception ignorado) { }
            boolean temPdf = pdf != null && pdf.isFile();
            if (temPdf) abrirArquivo(parent, pdf);
            Object[] op = temPdf ? new Object[]{"Imprimir na térmica", "✉  E-mail", "Fechar"}
                    : new Object[]{"Imprimir na térmica", "Fechar"};
            int r = JOptionPane.showOptionDialog(parent, "Pedido N. " + idVenda + " - " + d.descricao() + "\n"
                            + (temPdf ? "O cupom foi aberto." : "O PDF / XML deste cupom não está neste computador.\n"
                            + "A 2ª via na térmica é montada pelo banco de dados."),
                    "Pedido " + idVenda + " - " + d.descricao(),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, op, op[0]);
            if (r == 0) {
                imprimirCupomNaTermica(parent, d);
            } else if (r == 1 && temPdf) {
                email.EnvioEmail.abrir(parent, documentoEmail(idVenda, d, pdf));
            }
            return;
        }
        // NF-e: abre o DANFE e oferece o e-mail
        File pdf = pdfDocumento(parent, d);
        if (pdf == null) return;
        abrirArquivo(parent, pdf);
        email.EnvioEmail.oferecerEnvio(parent, "Pedido " + idVenda + " - " + d.descricao(),
                "O pedido N. " + idVenda + " já tem a " + d.descricao() + ". O DANFE foi aberto.", documentoEmail(idVenda, d, pdf));
    }

    /** 2ª via do cupom na térmica (montada pelo banco: itens, chave, QR Code). */
    private static void imprimirCupomNaTermica(Component parent, DocumentoFiscalPedido d) {
        if (d.idNota <= 0) {
            JOptionPane.showMessageDialog(parent, "Este cupom não está na tabela de notas deste sistema.\n"
                    + "Use Vendas > Reimprimir NFC-e (2ª via).", "Cupom NFC-e", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            fiscal.ConfigFiscal.carregar();
            fiscal.CupomNfce c = new fiscal.NfceRepository().carregarCupom(d.idNota);
            if (c.itens.isEmpty()) {
                JOptionPane.showMessageDialog(parent, "Este cupom não tem os itens gravados no banco.\n"
                        + "Imprima pelo PDF (abra o cupom e use Imprimir).", "Cupom NFC-e", JOptionPane.WARNING_MESSAGE);
                return;
            }
            c.segundaVia = true;
            fiscal.DanfeNfceEscPos.imprimir(c);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "Não foi possível imprimir o cupom:\n" + e.getMessage(),
                    "Cupom NFC-e", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static email.EnvioEmail.Documento documentoEmail(long idVenda, DocumentoFiscalPedido d, File pdf) {
        Map<String, Object> cab = VendaFinalizadaDAO.buscarCabecalho(idVenda);
        Object idCli = cab.get("id_cliente");
        return email.EnvioEmail.documento(d.nfce() ? email.ConfigEmail.Tipo.NFCE : email.ConfigEmail.Tipo.NFE,
                        String.valueOf(d.numero > 0 ? d.numero : idVenda))
                .cliente(idCli, texto(cab.get("nome_cliente")), email.EnvioEmail.emailDoCliente(String.valueOf(idCli)))
                .campo("valor", moeda(cab.get("valor_total")))
                .anexo(pdf)
                .anexo(email.EnvioEmail.xmlFiscal(d.chave, d.nfce() ? "nfce" : "nfe"));
    }

    private static File pdfDocumento(Component parent, DocumentoFiscalPedido d) {
        try {
            if (parent != null) parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            File f = d.pdf();
            if (f == null || !f.isFile()) throw new Exception("O PDF e o XML desta nota não estão neste computador.");
            return f;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "Não foi possível abrir o " + d.descricao() + ":\n" + e.getMessage(),
                    d.descricao(), JOptionPane.ERROR_MESSAGE);
            return null;
        } finally {
            if (parent != null) parent.setCursor(Cursor.getDefaultCursor());
        }
    }

    private static void abrirArquivo(Component parent, File f) {
        try {
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "Arquivo gerado, mas não foi possível abrir:\n" + f.getAbsolutePath(),
                    "Abrir", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static String usuarioLogado() {
        try {
            String u = SessaoUsuario.getInstancia().getUsuario();
            return u == null ? "" : u;
        } catch (Exception e) {
            return "";
        }
    }

    private static String texto(Object o) { return o == null ? "" : String.valueOf(o).trim(); }

    private static String moeda(Object o) {
        double v = o instanceof Number ? ((Number) o).doubleValue() : 0;
        return java.text.NumberFormat.getCurrencyInstance(new java.util.Locale("pt", "BR")).format(v);
    }

    /** true se todos os itens do pedido sao servico. */
    static boolean soServicos(long idVenda) {
        try {
            java.math.BigDecimal serv = nfse.NfseRepository.valorServicosDaVenda(idVenda);
            if (serv.signum() <= 0) return false;
            java.math.BigDecimal total = java.math.BigDecimal.ZERO;
            for (Object[] l : VendaFinalizadaDAO.buscarItens(idVenda)) {
                // buscarItens: ultima coluna numerica = valor total do item
                Object v = l[4];   // 1.31.4: a 6a posicao agora e o tipo do item sem valor
                if (v instanceof Number) total = total.add(new java.math.BigDecimal(v.toString()));
            }
            return total.signum() > 0 && serv.compareTo(total) >= 0;
        } catch (Exception e) {
            return false;
        }
    }
}
