package financeiro;


import javax.swing.*;
import java.util.prefs.Preferences;

/** Combo das contas (banco / caixa) para as baixas; lembra a ultima usada neste computador. */
final class ContasBanco {

    private ContasBanco() { }

    static final BancoDAO.ContaBanco NENHUMA = new BancoDAO.ContaBanco();

    static {
        NENHUMA.nome = "(não movimentar banco / caixa)";
    }

    static JComboBox<BancoDAO.ContaBanco> combo() {
        JComboBox<BancoDAO.ContaBanco> cb = new JComboBox<>();
        int ultima = 0;
        try {
            ultima = Preferences.userNodeForPackage(ContasBanco.class).getInt("conta", 0);
        } catch (Exception ignorado) { }
        BancoDAO.ContaBanco escolher = null, padrao = null;
        try {
            for (BancoDAO.ContaBanco c : new BancoDAO().contas(true)) {
                cb.addItem(c);
                if (c.id == ultima) escolher = c;
                if (c.padrao && padrao == null) padrao = c;
            }
        } catch (Exception ignorado) { }
        cb.addItem(NENHUMA);
        cb.setSelectedItem(escolher != null ? escolher : padrao != null ? padrao : cb.getItemAt(0));
        cb.setToolTipText("Banco ou caixa onde o dinheiro entrou / saiu (aparece no extrato - FI05)");
        return cb;
    }

    /** id da conta escolhida (0 = nenhuma) e grava como ultima usada. */
    static int escolhida(JComboBox<BancoDAO.ContaBanco> cb) {
        Object o = cb.getSelectedItem();
        int id = o instanceof BancoDAO.ContaBanco ? ((BancoDAO.ContaBanco) o).id : 0;
        try {
            Preferences.userNodeForPackage(ContasBanco.class).putInt("conta", id);
        } catch (Exception ignorado) { }
        return id;
    }
}
