package estoque;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.time.LocalDate;

/**
 * 1.10.0: as tres datas (opcionais) da locacao do equipamento: entrega prevista, dia do evento e retirada prevista.
 * Ao informar o evento, a retirada e sugerida no proximo dia util depois dele (evento na sexta, sabado ou domingo
 * -> segunda-feira). A retirada pode ser alterada a mao.
 */
public class PainelAgendaEquipamento extends JPanel {

    private final CampoData entrega = new CampoData();
    private final CampoData evento = new CampoData();
    private final CampoData retirada = new CampoData();
    private final JLabel dica = new JLabel(" ");
    private LocalDate ultimaSugestao;

    public PainelAgendaEquipamento() {
        super(new GridBagLayout());
        setBorder(new TitledBorder("Agenda (opcional) - aparece no Calendário de Equipamentos"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 6, 2, 6);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; c.gridy = 0; add(new JLabel("Entrega prevista:"), c);
        c.gridx = 1; add(entrega, c);
        c.gridx = 0; c.gridy = 1; add(new JLabel("Dia do evento:"), c);
        c.gridx = 1; add(evento, c);
        c.gridx = 0; c.gridy = 2; add(new JLabel("Retirada prevista:"), c);
        c.gridx = 1; add(retirada, c);
        dica.setFont(dica.getFont().deriveFont(Font.ITALIC, 11f));
        dica.setForeground(new Color(90, 90, 90));
        c.gridx = 0; c.gridy = 3; c.gridwidth = 2; add(dica, c);
        dica.setText("A retirada é sugerida no próximo dia útil depois do evento (sábado/domingo → segunda).");
        evento.aoMudar(this::sugerirRetirada);
    }

    private void sugerirRetirada() {
        LocalDate ev = evento.getDataOuNull();
        LocalDate atual = retirada.getDataOuNull();
        LocalDate sug = DatasEquipamento.retiradaSugerida(ev);
        // so troca se a retirada estiver vazia ou ainda for a sugestao anterior (nao apaga o que foi digitado a mao)
        if (sug != null && (atual == null || atual.equals(ultimaSugestao))) {
            retirada.setDataSilencioso(sug);
            dica.setText("Retirada sugerida: " + DatasEquipamento.diaDaSemana(sug) + " " + DatasEquipamento.fmt(sug)
                    + (DatasEquipamento.fimDeSemana(ev) ? "  (o evento cai no fim de semana)" : "") + " - pode alterar.");
        }
        ultimaSugestao = sug;
    }

    public void setDatas(LocalDate ent, LocalDate ev, LocalDate ret) {
        entrega.setDataSilencioso(ent);
        evento.setDataSilencioso(ev);
        retirada.setDataSilencioso(ret);
        ultimaSugestao = DatasEquipamento.retiradaSugerida(ev);
    }

    public LocalDate getEntrega() { return entrega.getData(); }
    public LocalDate getEvento() { return evento.getData(); }
    public LocalDate getRetirada() { return retirada.getData(); }

    /** null = ok; senao a mensagem do problema. */
    public String validar() {
        LocalDate ent, ev, ret;
        try { ent = getEntrega(); } catch (Exception e) { return "Data de entrega inválida (use dd/mm/aaaa)."; }
        try { ev = getEvento(); } catch (Exception e) { return "Data do evento inválida (use dd/mm/aaaa)."; }
        try { ret = getRetirada(); } catch (Exception e) { return "Data de retirada inválida (use dd/mm/aaaa)."; }
        if (ev != null && ret != null && ret.isBefore(ev)) return "A retirada (" + DatasEquipamento.fmt(ret) + ") está antes do evento (" + DatasEquipamento.fmt(ev) + ").";
        if (ent != null && ret != null && ret.isBefore(ent)) return "A retirada (" + DatasEquipamento.fmt(ret) + ") está antes da entrega (" + DatasEquipamento.fmt(ent) + ").";
        return null;
    }

    /** Dialogo para mudar a agenda de equipamentos ja com o cliente. Devolve true se gravou. */
    public static boolean editar(Component pai, EquipamentoRepository repo, java.util.List<Integer> ids, String descricao,
                                 LocalDate ent, LocalDate ev, LocalDate ret) {
        PainelAgendaEquipamento p = new PainelAgendaEquipamento();
        p.setDatas(ent, ev, ret);
        JPanel raiz = new JPanel(new BorderLayout(6, 6));
        JLabel l = new JLabel("<html>" + descricao.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</html>");
        raiz.add(l, BorderLayout.NORTH);
        raiz.add(p, BorderLayout.CENTER);
        while (true) {
            int op = JOptionPane.showConfirmDialog(pai, raiz, "Agenda do equipamento (entrega / evento / retirada)",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (op != JOptionPane.OK_OPTION) return false;
            String erro = p.validar();
            if (erro != null) { JOptionPane.showMessageDialog(pai, erro, "Agenda", JOptionPane.WARNING_MESSAGE); continue; }
            try {
                repo.agendar(ids, p.getEntrega(), p.getEvento(), p.getRetirada());
                return true;
            } catch (Exception e) {
                JOptionPane.showMessageDialog(pai, "Não foi possível gravar a agenda:\n" + e.getMessage(), "Agenda", JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }
    }
}
