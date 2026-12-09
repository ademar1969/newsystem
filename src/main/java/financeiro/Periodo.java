package financeiro;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Calendar;
import java.util.Date;

/** Campos "de / ate" + atalhos (hoje, este mes, mes passado, 30 dias, ano) usados nas telas gerenciais. */
final class Periodo {

    final JTextField txtDe = new JTextField(8);
    final JTextField txtAte = new JTextField(8);
    final JComboBox<String> cbAtalho = new JComboBox<>(new String[]{"Este mês", "Mês passado", "Últimos 30 dias", "Hoje", "Este ano", "Personalizado"});

    Periodo(int atalho) {
        cbAtalho.setSelectedIndex(atalho);
        aplicar();
        cbAtalho.addActionListener(e -> aplicar());
    }

    private void aplicar() {
        Date hoje = Titulo.hoje();
        Calendar c = Calendar.getInstance();
        c.setTime(hoje);
        Date de = hoje, ate = hoje;
        switch (cbAtalho.getSelectedIndex()) {
            case 0: c.set(Calendar.DAY_OF_MONTH, 1); de = c.getTime(); c.add(Calendar.MONTH, 1); c.add(Calendar.DAY_OF_MONTH, -1); ate = c.getTime(); break;
            case 1: c.set(Calendar.DAY_OF_MONTH, 1); c.add(Calendar.MONTH, -1); de = c.getTime(); c.add(Calendar.MONTH, 1); c.add(Calendar.DAY_OF_MONTH, -1); ate = c.getTime(); break;
            case 2: de = DialogoTitulo.mais(hoje, -29); break;
            case 3: break;
            case 4: c.set(Calendar.DAY_OF_YEAR, 1); de = c.getTime(); c.set(Calendar.MONTH, Calendar.DECEMBER); c.set(Calendar.DAY_OF_MONTH, 31); ate = c.getTime(); break;
            default: return;
        }
        txtDe.setText(Fmt.data(de));
        txtAte.setText(Fmt.data(ate));
    }

    Date de() { return DialogoTitulo.lerData(txtDe.getText()); }

    Date ate() { return DialogoTitulo.lerData(txtAte.getText()); }

    boolean valido(Component pai) {
        Date d = de(), a = ate();
        if (d == null || a == null || a.before(d)) {
            Ui.aviso(pai, "Período inválido (dd/mm/aaaa).");
            return false;
        }
        return true;
    }

    String texto() { return txtDe.getText() + " a " + txtAte.getText(); }

    /** Grupo "Criterios de selecao" com o periodo, os componentes extras e o botao Executar (F8). */
    JPanel criterios(Runnable executar, JComponent... extras) {
        JPanel sel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        sel.setOpaque(false);
        sel.add(Ui.rotulo("Período"));
        sel.add(cbAtalho);
        sel.add(Ui.rotulo("de"));
        sel.add(txtDe);
        sel.add(Ui.rotulo("até"));
        sel.add(txtAte);
        // botoes Hoje / Mes anterior / Mes atual / Ano: escolhem o atalho do combo e executam
        sel.add(AtalhosPeriodo.botoes(qual -> {
            int[] indiceCombo = {3, 1, 0, 4};   // Hoje, Mes passado, Este mes, Este ano
            cbAtalho.setSelectedIndex(indiceCombo[qual]);
            executar.run();
        }));
        for (JComponent c : extras) {
            sel.add(Box.createHorizontalStrut(4));
            sel.add(c);
        }
        JButton b = Ui.icone(Ui.botaoPrincipal("Executar  F8"), Icones.Tipo.EXECUTAR);
        b.addActionListener(e -> executar.run());
        sel.add(b);
        txtDe.addActionListener(e -> executar.run());
        txtAte.addActionListener(e -> executar.run());
        txtDe.addKeyListener(new java.awt.event.KeyAdapter() { @Override public void keyTyped(java.awt.event.KeyEvent e) { cbAtalho.setSelectedIndex(5); } });
        txtAte.addKeyListener(new java.awt.event.KeyAdapter() { @Override public void keyTyped(java.awt.event.KeyEvent e) { cbAtalho.setSelectedIndex(5); } });
        JPanel g = Ui.grupo("Critérios de seleção", sel);
        g.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(6, 8, 4, 8), g.getBorder()));
        return g;
    }

    static JComponent moldura(JComponent g) {
        g.setBorder(BorderFactory.createLineBorder(TemaPadrao.BORDA));
        return g;
    }
}
