package financeiro;


import javax.swing.*;
import java.awt.*;
import java.util.Calendar;
import java.util.Date;

/**
 * Botoes de periodo rapido ao lado dos campos "De / ate", para nao precisar digitar as datas:
 *   Hoje | Mes anterior | Mes atual | Ano
 * Preenche os dois campos e, se informado, executa a consulta da tela.
 */
public final class AtalhosPeriodo {

    public static final int HOJE = 0, MES_ANTERIOR = 1, MES_ATUAL = 2, ANO = 3;
    private static final String[] NOMES = {"Hoje", "Mês anterior", "Mês atual", "Ano"};
    private static final String[] DICAS = {
            "Somente hoje",
            "Do dia 1º ao último dia do mês passado",
            "Do dia 1º ao último dia deste mês",
            "De 01/01 a 31/12 deste ano"};

    private AtalhosPeriodo() { }

    /** Painel com os 4 botoes para os campos de/ate. aoEscolher (pode ser null) roda depois de preencher. */
    public static JPanel botoes(JTextField txtDe, JTextField txtAte, Runnable aoEscolher) {
        return botoes((qual) -> {
            if (!txtDe.isEnabled() || !txtAte.isEnabled()) return;
            Date[] p = periodo(qual);
            txtDe.setText(Fmt.data(p[0]));
            txtAte.setText(Fmt.data(p[1]));
            if (aoEscolher != null) aoEscolher.run();
        });
    }

    /** Painel com os 4 botoes; cada clique chama acao com HOJE, MES_ANTERIOR, MES_ATUAL ou ANO. */
    static JPanel botoes(java.util.function.IntConsumer acao) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        p.setOpaque(false);
        for (int i = 0; i < NOMES.length; i++) {
            final int qual = i;
            JButton b = new JButton(NOMES[i]);
            b.setMargin(new Insets(2, 7, 2, 7));
            b.setFocusable(false);
            b.setToolTipText(DICAS[i]);
            b.putClientProperty(CoresBotoes.CHAVE, CoresBotoes.CONSULTA);   // amarelo: e uma consulta
            b.addActionListener(e -> acao.accept(qual));
            p.add(b);
        }
        return p;
    }

    /** {de, ate} do atalho escolhido, a partir de hoje. */
    public static Date[] periodo(int qual) {
        Calendar c = Calendar.getInstance();
        zerarHora(c);
        Date hoje = c.getTime();
        switch (qual) {
            case MES_ANTERIOR:
                c.set(Calendar.DAY_OF_MONTH, 1);
                c.add(Calendar.MONTH, -1);
                Date ini = c.getTime();
                c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
                return new Date[]{ini, c.getTime()};
            case MES_ATUAL:
                c.set(Calendar.DAY_OF_MONTH, 1);
                Date i2 = c.getTime();
                c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
                return new Date[]{i2, c.getTime()};
            case ANO:
                c.set(Calendar.DAY_OF_YEAR, 1);
                Date i3 = c.getTime();
                c.set(Calendar.MONTH, Calendar.DECEMBER);
                c.set(Calendar.DAY_OF_MONTH, 31);
                return new Date[]{i3, c.getTime()};
            default:
                return new Date[]{hoje, hoje};
        }
    }

    private static void zerarHora(Calendar c) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
    }
}
