package financeiro;

import javax.swing.JComponent;
import java.awt.Component;
import java.util.Date;

/**
 * 1.34.0 - FINANCEIRO no NewSystem (telas vindas do VendasNFe, gravando no banco do NewSystem).
 *
 *   FI01 Contas a pagar · FI02 Contas a receber · FI03 Fluxo de caixa · FI05 Bancos e caixa
 *   FI04 Despesas (lê cupom, DANFE em PDF ou XML) · BC01 Bens de consumo
 *   FI06 Aviso de contas vencendo · CT01 Plano de contas e centros de custo · RL06 DRE gerencial
 *
 * Tabelas criadas na primeira abertura: fin_titulo, fin_baixa, fin_categoria, fin_conta, fin_conta_mov,
 * plano_conta e centro_custo. As vendas do NewSystem (tabela vendas) entram no DRE como receita.
 */
public final class ModuloFinanceiro {

    private ModuloFinanceiro() { }

    /** {código, título da aba} na ordem do menu. */
    public static final String[][] TELAS = {
            {"FI01", "Contas a pagar"}, {"FI02", "Contas a receber"}, {"FI03", "Fluxo de caixa"}, {"FI04", "Despesas - ler documento"},
            {"BC01", "Bens de consumo"},
            {"FI05", "Bancos e caixa"}, {"CT01", "Plano de contas"}, {"RL06", "DRE gerencial"}};

    /** Título da aba da tela (null = código desconhecido ou não é aba). */
    public static String titulo(String codigo) {
        for (String[] t : TELAS) if (t[0].equalsIgnoreCase(codigo)) return codigo.toUpperCase() + " - " + t[1];
        return null;
    }

    /** Cria a tela do código (para abrir em aba). FI06 é uma janela: use {@link #avisoVencimentos}. */
    public static JComponent criar(String codigo) {
        switch (codigo == null ? "" : codigo.toUpperCase()) {
            case "FI01": return new TelaTitulos(Titulo.PAGAR);
            case "FI02": return new TelaTitulos(Titulo.RECEBER);
            case "FI03": return new TelaFluxoCaixa();
            case "FI04": return new TelaDespesas();
            case "BC01": return new TelaBensConsumo();
            case "FI05": return new TelaBancos();
            case "CT01": return new TelaPlanoContas();
            case "RL06": return new TelaDRE();
            default: return null;
        }
    }

    /** Código da tela de títulos do tipo (P = pagar, R = receber). */
    public static String codigoTitulos(String tipo) { return Titulo.RECEBER.equals(tipo) ? "FI02" : "FI01"; }

    /** Na tela de contas a pagar / receber já aberta, posiciona no título. */
    public static void localizar(Component tela, int tituloId, Date vencimento) {
        if (tela instanceof TelaTitulos) ((TelaTitulos) tela).localizar(tituloId, vencimento);
    }

    /** FI06: contas a pagar vencidas e vencendo. */
    public static void avisoVencimentos(Component pai) { DialogoVencimentos.abrir(pai); }

    /** Ao entrar no sistema: mostra as contas vencidas / vencendo (no máximo 1 vez por dia, pode desligar). */
    public static void avisarAoEntrar(java.awt.Window principal) {
        try {
            DialogoVencimentos.avisarAoEntrar(principal);
        } catch (Throwable ignorado) { }
    }

    public static final int MSG_SUCESSO = Ui.MSG_SUCESSO, MSG_INFO = Ui.MSG_INFO, MSG_AVISO = Ui.MSG_AVISO, MSG_ERRO = Ui.MSG_ERRO;
}
