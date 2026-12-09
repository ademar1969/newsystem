package estoque;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.10.0 - Menu Estoque > Controle de Anexos (OPCIONAL).
 * Ligado: depois de gravar uma venda com chopeira (ou chopp), abre a leitura dos codigos de barras da chopeira, do
 * barril, do cilindro de CO2 e do transformador. Aqui: ligar/desligar, historico (procura por venda, codigo ou cliente)
 * e "Ler anexos de uma venda" (para uma venda ja gravada).
 */
public class TelaControleAnexos extends JPanel {

    private final String usuario;
    private final KitEquipamentoRepository repo = new KitEquipamentoRepository();
    private final JCheckBox ckAtivo = new JCheckBox("Ler os códigos de barras na venda (chopeira, barril, cilindro, transformador)");
    private final JTextField txtFiltro = new JTextField(20);
    private final Modelo modelo = new Modelo();
    private final JTable tabela = new JTable(modelo);
    private final JLabel lblStatus = new JLabel(" ");

    public TelaControleAnexos(String usuario) {
        this.usuario = usuario;
        setLayout(new BorderLayout(8, 8));
        setBorder(new EmptyBorder(8, 8, 8, 8));
        JPanel topo = new JPanel(new BorderLayout(4, 4));
        JLabel tit = new JLabel("<html><span style='font-size:13pt'><b>Controle de Anexos</b></span> (opcional)<br>"
                + "Com a leitura ligada, ao gravar uma venda com chopeira ou chopp abre a tela para passar o leitor no código de barras "
                + "da <b>chopeira</b>, do <b>barril</b>, do <b>cilindro de CO2</b> e do <b>transformador</b>. As unidades lidas vão para o "
                + "cliente ligadas à venda e tudo fica no campo <b>Acompanha</b> (observação) e na Ordem de Entrega A4.<br>"
                + "<i>As etiquetas com código de barras saem em Estoque &gt; Impressão de Etiquetas &gt; aba Equipamentos.</i></html>");
        tit.setForeground(new Color(10, 42, 74));
        topo.add(tit, BorderLayout.NORTH);
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        ckAtivo.setFont(ckAtivo.getFont().deriveFont(Font.BOLD));
        l1.add(ckAtivo);
        JButton bLer = new JButton("Ler anexos de uma venda já gravada...");
        l1.add(bLer);
        topo.add(l1, BorderLayout.CENTER);
        JPanel l2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        l2.add(new JLabel("Procurar (nº da venda, código lido, cliente ou equipamento):"));
        l2.add(txtFiltro);
        JButton bBuscar = new JButton("Buscar");
        l2.add(bBuscar);
        topo.add(l2, BorderLayout.SOUTH);
        add(topo, BorderLayout.NORTH);
        tabela.setAutoCreateRowSorter(true);
        tabela.setRowHeight(22);
        tabela.setFillsViewportHeight(true);
        add(new JScrollPane(tabela), BorderLayout.CENTER);
        add(lblStatus, BorderLayout.SOUTH);

        ckAtivo.setSelected(KitEquipamentoRepository.anexosAtivo());
        ckAtivo.addActionListener(e -> {
            try {
                KitEquipamentoRepository.definirAnexosAtivo(ckAtivo.isSelected());
                lblStatus.setText(ckAtivo.isSelected() ? "Leitura LIGADA: abre ao gravar venda com chopeira ou chopp." : "Leitura desligada.");
            } catch (Exception ex) {
                ckAtivo.setSelected(!ckAtivo.isSelected());
                JOptionPane.showMessageDialog(this, "Não foi possível gravar:\n" + ex.getMessage(), "Anexos", JOptionPane.ERROR_MESSAGE);
            }
        });
        bBuscar.addActionListener(e -> buscar());
        txtFiltro.addActionListener(e -> buscar());
        bLer.addActionListener(e -> lerVendaGravada());
        buscar();
    }

    private void buscar() {
        lblStatus.setText("buscando...");
        String f = txtFiltro.getText().trim();
        new SwingWorker<List<KitEquipamentoRepository.Anexo>, Void>() {
            @Override protected List<KitEquipamentoRepository.Anexo> doInBackground() throws Exception { return repo.anexos(f); }

            @Override protected void done() {
                try {
                    List<KitEquipamentoRepository.Anexo> l = get();
                    modelo.set(l);
                    lblStatus.setText(l.size() + " leitura(s)" + (f.isEmpty() ? " (últimas 500)" : ""));
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    lblStatus.setText("erro: " + t.getMessage());
                }
            }
        }.execute();
    }

    /** Abre a leitura para uma venda ja gravada (chopeiras da venda pela agenda / itens controlados). */
    private void lerVendaGravada() {
        String s = JOptionPane.showInputDialog(this, "Número da venda:", "Ler anexos", JOptionPane.QUESTION_MESSAGE);
        if (s == null || s.replaceAll("[^0-9]", "").isEmpty()) return;
        long venda = Long.parseLong(s.replaceAll("[^0-9]", ""));
        try (Connection c = util.Conexao.getConexao()) {
            TabelasEstoque.garantir(c);
            int idCli = 0;
            String nome = "";
            String pk = "id";
            try (PreparedStatement t = c.prepareStatement("SELECT id FROM vendas LIMIT 0")) { t.executeQuery().close(); } catch (Exception semId) { pk = "id_venda"; }
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM vendas WHERE " + pk + " = ?")) {
                ps.setLong(1, venda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) { JOptionPane.showMessageDialog(this, "Venda " + venda + " não encontrada.", "Anexos", JOptionPane.WARNING_MESSAGE); return; }
                    ResultSetMetaData md = rs.getMetaData();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        String col = md.getColumnLabel(i).toLowerCase();
                        if (col.equals("id_cliente") || col.equals("cod_cliente")) { try { idCli = rs.getInt(i); } catch (Exception ignorado) { } }
                        if (col.equals("nome_cliente") && rs.getString(i) != null) nome = rs.getString(i).trim();
                    }
                }
            }
            BigDecimal litros = KitEquipamentoRepository.litrosDaVenda(c, venda);
            List<DialogoAnexosVenda.Principal> ps = new ArrayList<>();
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT CAST(i.codigo_produto AS UNSIGNED) ctrl, SUM(i.quantidade) q, MAX(p.descricao) d FROM itens_venda i "
                            + "JOIN produto_complemento pc ON pc.controle = CAST(i.codigo_produto AS UNSIGNED) AND pc.controla_unidades = 1 "
                            + "LEFT JOIN produtos p ON p.controle = CAST(i.codigo_produto AS UNSIGNED) WHERE i.venda_id = ? GROUP BY ctrl")) {
                p.setLong(1, venda);
                try (ResultSet rs = p.executeQuery()) {
                    while (rs.next()) {
                        int ctrl = rs.getInt(1);
                        String acomp = EquipamentoRepository.acompanhaDaVenda(c, venda, ctrl);
                        if (acomp == null) acomp = KitEquipamentoRepository.textoAcompanha(c, ctrl, litros);
                        ps.add(new DialogoAnexosVenda.Principal(ctrl, rs.getString(3), (int) Math.round(rs.getDouble(2)), acomp));
                    }
                }
            } catch (Exception semComplemento) {
                System.err.println("[Anexos] " + semComplemento.getMessage());
            }
            if (DialogoAnexosVenda.abrir(this, usuario, venda, idCli, nome, ps, litros)) buscar();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível abrir a venda:\n" + e.getMessage(), "Anexos", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static class Modelo extends AbstractTableModel {
        private static final String[] COLS = {"Data", "Venda", "Cliente", "Tipo", "Código lido", "Equipamento", "Usuário"};
        private final SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        private List<KitEquipamentoRepository.Anexo> dados = new ArrayList<>();

        void set(List<KitEquipamentoRepository.Anexo> l) { dados = l; fireTableDataChanged(); }

        @Override public int getRowCount() { return dados.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            KitEquipamentoRepository.Anexo a = dados.get(r);
            switch (c) {
                case 0: return a.data == null ? "" : df.format(a.data);
                case 1: return a.vendaId;
                case 2: return (a.clienteId.isEmpty() ? "" : a.clienteId + " - ") + a.clienteNome;
                case 3: return a.tipo;
                case 4: return a.codigo;
                case 5: return a.descricao + (a.unidadeId == null ? "  (código livre)" : "");
                case 6: return a.usuario;
                default: return "";
            }
        }
    }
}
