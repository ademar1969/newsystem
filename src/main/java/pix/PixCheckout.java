package pix;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Ponto unico usado pela tela de fechamento (F12) para receber via PIX.
 *
 *   PixCheckout.Resultado r = PixCheckout.receber(this, total, idCliente, nome, cpf, ip, "Venda PDV");
 *   if (!r.pago) return;          // venda continua aberta
 *   ... segue a finalizacao; depois de gravar a venda: PixCheckout.vincularVenda(r.txid, idVenda)
 */
public final class PixCheckout {

    private PixCheckout() { }

    public static class Resultado {
        public boolean pago;
        public boolean baixaManual;
        public String txid = "";
        public String e2eid = "";
        public int contaId;
    }

    public static Resultado receber(Component pai, double total, int idCliente, String nomeCliente, String cpfCnpj,
                                    String ipTerminal, String descricao) {
        Resultado r = new Resultado();
        BigDecimal valor = BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP);
        if (valor.signum() <= 0) {
            r.pago = true; // nada a cobrar
            return r;
        }

        PixConta conta;
        try {
            conta = new PixRepository().contaPadrao();
        } catch (Exception e) {
            conta = null;
            System.err.println("[PIX] Não foi possível ler as contas PIX: " + e);
        }
        if (conta == null) {
            int op = JOptionPane.showConfirmDialog(pai,
                    "Nenhuma conta PIX ativa cadastrada (Financeiro > Contas PIX / QR Code).\n\n"
                            + "Sem a conta o sistema não gera o QR Code nem dá baixa automática.\n\n"
                            + "Você CONFERIU o PIX de " + PixConta.reais(valor) + " na conta da loja e quer finalizar assim mesmo?",
                    "PIX", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            r.pago = op == JOptionPane.YES_OPTION;
            r.baixaManual = r.pago;
            return r;
        }

        Window dono = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        String usuario = usuarioLogado();
        String solicitacao = (descricao == null || descricao.trim().isEmpty() ? "Compra" : descricao.trim())
                + (nomeCliente == null || nomeCliente.trim().isEmpty() ? "" : " - " + nomeCliente.trim());
        DialogoCobrancaPix d = new DialogoCobrancaPix(dono, conta, valor, idCliente, nomeCliente, cpfCnpj,
                ipTerminal, usuario, solicitacao);
        d.setVisible(true);

        r.pago = d.isPago();
        r.baixaManual = d.isBaixaManual();
        r.txid = d.getTxid();
        r.e2eid = d.getE2eid();
        r.contaId = conta.id;
        return r;
    }

    /** Liga o PIX recebido a venda gravada (tabela vendas). */
    public static void vincularVenda(String txid, long idVenda) {
        new PixRepository().vincularVenda(txid, idVenda);
    }

    /** Liga o PIX recebido ao pedido gerado pela NFC-e / NF-e (pedidos_finalizados). */
    public static void vincularPedido(String txid, int idPedido) {
        new PixRepository().vincularPedido(txid, idPedido);
    }

    static String usuarioLogado() {
        try {
            String u = visao.SessaoUsuario.getInstancia().getUsuario();
            return u == null ? "" : u;
        } catch (Throwable t) {
            return "";
        }
    }
}
