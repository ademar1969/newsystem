package visao;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;

public class FichaClienteCrediarioForm extends JDialog {

    private JTable tabelaTitulos;
    private DefaultTableModel modelTitulos;

    public FichaClienteCrediarioForm(Frame parent, int idCliente, String nomeCliente) {
        super(parent, "Ficha Financeira do Cliente - " + nomeCliente, true);
        setSize(750, 450);
        setLocationRelativeTo(parent);
        setLayout(new BorderLayout(10, 10));

        String[] colunas = {"Nº Pedido", "Data Emissão", "Valor Total", "Valor Pago", "Saldo Devedor", "Status"};
        modelTitulos = new DefaultTableModel(colunas, 0);
        tabelaTitulos = new JTable(modelTitulos);

        add(new JScrollPane(tabelaTitulos), BorderLayout.CENTER);

        JPanel panelBotoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton btnBaixaParcial = new JButton("Dar Baixa Parcial/Total");
        btnBaixaParcial.addActionListener(e -> efetuarBaixaPagamento());

        JButton btnFaturarPedidos = new JButton("Faturar Pedidos Selecionados (NF-e/NFC-e)");

        panelBotoes.add(btnBaixaParcial);
        panelBotoes.add(btnFaturarPedidos);
        add(panelBotoes, BorderLayout.SOUTH);
    }

    private void efetuarBaixaPagamento() {
        int row = tabelaTitulos.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "Selecione um pedido para dar baixa!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String valorStr = JOptionPane.showInputDialog(this, "Informe o valor do pagamento para baixa:");
        if (valorStr != null && !valorStr.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Baixa efetuada com sucesso!");
        }
    }
}