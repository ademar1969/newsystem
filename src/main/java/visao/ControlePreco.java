package visao;

import java.awt.Component;
import java.awt.Toolkit;
import java.util.List;
import javax.swing.JOptionPane;

/**
 * ============================================================================
 *  CONTROLE DE PREÇO - regra única usada no PDV (Tela de Vendas) e no Orçamento
 * ============================================================================
 *  Exemplo: produto 942563 PUXA FIO - custo 22,00 / preço de venda 50,00 / preço margem 52,50
 *
 *   valor <  custo                     -> permite lançar; no fechamento pede a senha de 2 ADMINISTRADORES
 *   custo <= valor < preço de venda    -> permite lançar; no fechamento pede a senha de 1 ADMINISTRADOR
 *   valor >= preço de venda            -> liberado (entre o preço de venda e o preço margem, e acima)
 *
 *  Ao lançar/alterar o item o sistema só mostra a MENSAGEM; as senhas são pedidas
 *  no fechamento (F12 no PDV / Salvar no Orçamento).
 *
 *  Preço de venda = campo preco (preco_venda) do cadastro.
 *  Preço margem   = campo preco_margem (sem ele: preço de venda + 5%).
 * ============================================================================
 */
public final class ControlePreco {

    /** Tolerância de centavos nas comparações (evita erro de arredondamento do double). */
    public static final double TOLERANCIA = 0.001;

    /** Quantos itens aparecem por extenso nas mensagens (o resto vira "... e mais N"). */
    public static final int MAX_ITENS_MENSAGEM = 8;

    /** Quantas senhas de administrador o valor exige. */
    public enum Faixa {
        LIBERADO(0), ABAIXO_PRECO_VENDA(1), ABAIXO_CUSTO(2);

        public final int senhas;
        Faixa(int senhas) { this.senhas = senhas; }
    }

    private ControlePreco() { }

    /** Classifica o valor praticado. Custo ou preço de venda zerados (sem cadastro) não são conferidos. */
    public static Faixa classificar(double valor, double precoVenda, double custo) {
        if (custo > 0 && valor < custo - TOLERANCIA) return Faixa.ABAIXO_CUSTO;
        if (precoVenda > 0 && valor < precoVenda - TOLERANCIA) return Faixa.ABAIXO_PRECO_VENDA;
        return Faixa.LIBERADO;
    }

    /** Preço margem padrão quando o cadastro não tem preco_margem: preço de venda + 5%. */
    public static double precoMargemPadrao(double precoVenda) {
        return Math.round(precoVenda * 1.05 * 100.0) / 100.0;
    }

    /**
     * Aviso no momento em que o item é lançado/alterado (só mensagem, a senha é pedida no fechamento).
     * Não mostra nada se o valor estiver liberado.
     *
     * @param momentoSenha ex.: "ao FINALIZAR A VENDA (F12)" ou "ao SALVAR o orçamento"
     */
    public static Faixa avisar(Component pai, Object descricao, double valor, double precoVenda, double custo,
                               String momentoSenha) {
        String item = descricao == null ? "" : descricao.toString().trim();
        Faixa faixa = classificar(valor, precoVenda, custo);
        if (faixa == Faixa.ABAIXO_CUSTO) {
            Toolkit.getDefaultToolkit().beep();
            JOptionPane.showMessageDialog(pai,
                    String.format("ATENÇÃO: VALOR ABAIXO DO PREÇO DE CUSTO!\n\n"
                                    + "%s\n"
                                    + "Valor: R$ %.2f   |   Custo: R$ %.2f\n\n"
                                    + "O item será lançado, mas %s\n"
                                    + "será exigida a senha de DOIS administradores.",
                            item, valor, custo, momentoSenha),
                    "Abaixo do Custo", JOptionPane.WARNING_MESSAGE);
        } else if (faixa == Faixa.ABAIXO_PRECO_VENDA) {
            JOptionPane.showMessageDialog(pai,
                    String.format("Atenção: valor abaixo do Preço de Venda.\n\n"
                                    + "%s\n"
                                    + "Valor: R$ %.2f   |   Preço de Venda: R$ %.2f\n\n"
                                    + "O item será lançado, mas %s\n"
                                    + "será exigida a senha de UM administrador.",
                            item, valor, precoVenda, momentoSenha),
                    "Aviso - Valor Abaixo do Preço de Venda", JOptionPane.WARNING_MESSAGE);
        }
        return faixa;
    }

    /**
     * Pede as senhas no fechamento, conforme os itens:
     *  - há item abaixo do custo -> mostra a lista e pede 2 administradores (vale também para os
     *    itens abaixo do preço de venda);
     *  - só itens abaixo do preço de venda -> pede 1 administrador;
     *  - nenhum -> não pede nada.
     *
     * @param itensAbaixoCusto  linhas descritivas dos itens abaixo do custo
     * @param itensAbaixoVenda  linhas descritivas dos itens abaixo do preço de venda (e >= custo)
     * @param operacao          ex.: "Venda" ou "Orçamento" (usado nos títulos)
     * @return quem autorizou: "" se não precisou; "ADM1" ou "ADM1 / ADM2"; null se cancelou / errou a senha
     */
    public static String autorizar(Component pai, List<String> itensAbaixoCusto, List<String> itensAbaixoVenda,
                                   String operacao) {
        if (!itensAbaixoCusto.isEmpty()) {
            String extra = itensAbaixoVenda.isEmpty() ? ""
                    : "\n\nTambém há " + itensAbaixoVenda.size() + " item(ns) abaixo do Preço de Venda\n"
                    + "(ficam autorizados pelas mesmas senhas).";
            Toolkit.getDefaultToolkit().beep();
            JOptionPane.showMessageDialog(pai,
                    "ATENÇÃO: " + operacao.toLowerCase() + " com item(ns) ABAIXO DO PREÇO DE CUSTO:\n\n"
                            + listarParaMensagem(itensAbaixoCusto) + extra
                            + "\n\nÉ necessária a senha de DOIS administradores.",
                    operacao + " Abaixo do Custo", JOptionPane.WARNING_MESSAGE);

            String[] admins = AutorizacaoAdmin.solicitarDoisAdministradores(pai, operacao + " abaixo do Custo",
                    operacao + " com " + itensAbaixoCusto.size() + " item(ns) abaixo do preço de custo.");
            if (admins == null) return null;
            return admins[0] + " / " + admins[1];
        }
        if (!itensAbaixoVenda.isEmpty()) {
            return AutorizacaoAdmin.solicitar(pai, operacao + " abaixo do Preço de Venda",
                    "Itens com valor abaixo do Preço de Venda:\n" + listarParaMensagem(itensAbaixoVenda)
                            + "\nÉ necessária a senha de um administrador.");
        }
        return "";
    }

    /** Quantos administradores constam em "ADM1 / ADM2" (0, 1 ou 2). */
    public static int senhasNoAutorizador(String autorizadoPor) {
        if (autorizadoPor == null || autorizadoPor.trim().isEmpty()) return 0;
        return autorizadoPor.contains(" / ") ? 2 : 1;
    }

    /** Junta as linhas para a mensagem, limitando a quantidade para a janela não ficar enorme. */
    public static String listarParaMensagem(List<String> itens) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < itens.size() && i < MAX_ITENS_MENSAGEM; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(itens.get(i));
        }
        if (itens.size() > MAX_ITENS_MENSAGEM) {
            sb.append("\n... e mais ").append(itens.size() - MAX_ITENS_MENSAGEM).append(" item(ns)");
        }
        return sb.toString();
    }
}
