package relatoriovendas;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.time.LocalDate;

/**
 * 1.10.0 - Menu Controle de Equipamentos > Relatorio de Retirada com Rota.
 * Clientes com retirada (ou entrega / evento) marcada no periodo, na ordem da rota pelas coordenadas.
 * Saidas: tela, A4, PDF, e-mail, termica e o mapa com a rota.
 */
public class TelaRotaRetirada extends PainelRelatorio {

    private JComboBox<RotaRetiradaRelatorio.Tipo> cbTipo;
    private JCheckBox ckAtrasadas, ckVoltar;
    private volatile RotaRetiradaRelatorio.Resultado ultimo;

    public TelaRotaRetirada(String usuario) {
        this(usuario, LocalDate.now());
    }

    public TelaRotaRetirada(String usuario, LocalDate dia) {
        super(usuario, "Relatório de Retirada com Rota",
                "Equipamentos com retirada marcada (ou entrega / evento), na ordem da rota pelas coordenadas dos clientes.<br>"
                        + "<i>Primeira vez de cada endereço: busca a coordenada no OpenStreetMap (1 por segundo) e guarda.</i>");
        rbSintetico.setText("Sintético (uma linha por cliente)");
        rbAnalitico.setText("Analítico (cada equipamento)");
        txtIni.setText(dia.format(DIA));
        txtFim.setText(dia.format(DIA));
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        cbTipo = new JComboBox<>(RotaRetiradaRelatorio.Tipo.values());
        cbTipo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                return super.getListCellRendererComponent(l, v instanceof RotaRetiradaRelatorio.Tipo ? ((RotaRetiradaRelatorio.Tipo) v).nome : v, i, s, f);
            }
        });
        ckAtrasadas = new JCheckBox("Incluir retiradas atrasadas (data já passou e o equipamento ainda está com o cliente)", true);
        ckVoltar = new JCheckBox("Rota volta para a empresa no fim", true);
        cbTipo.addActionListener(e -> ckAtrasadas.setEnabled(cbTipo.getSelectedItem() == RotaRetiradaRelatorio.Tipo.RETIRADA));
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(cbTipo);
        l1.add(new JLabel("   "));
        l1.add(ckVoltar);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Rota de:"), c);
        c.gridx = 1; p.add(l1, c);
        c.gridx = 1; c.gridy = linha + 1; p.add(ckAtrasadas, c);
        return linha + 2;
    }

    @Override protected void botoesExtras(JPanel bts) {
        JButton b = new JButton("Abrir rota no mapa");
        b.setToolTipText("Mapa com as paradas numeradas, a linha da rota e links do Google Maps (para o celular do motorista)");
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.addActionListener(e -> abrirMapa());
        bts.add(b);
    }

    private void abrirMapa() {
        RotaRetiradaRelatorio.Resultado r = ultimo;
        if (r == null) {
            aviso("Clique primeiro em \"Visualizar na tela\" para montar a rota.");
            return;
        }
        try {
            File f = RotaRetiradaRelatorio.mapaHtml(r);
            Desktop.getDesktop().browse(f.toURI());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível abrir o mapa:\n" + e.getMessage(), "Rota", JOptionPane.ERROR_MESSAGE);
        }
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        RotaRetiradaRelatorio.Filtro f = new RotaRetiradaRelatorio.Filtro();
        f.ini = ini;
        f.fim = fim;
        f.analitico = analitico;
        f.tipo = (RotaRetiradaRelatorio.Tipo) cbTipo.getSelectedItem();
        f.atrasadas = ckAtrasadas.isSelected();
        f.voltar = ckVoltar.isSelected();
        RotaRetiradaRelatorio.Resultado r = new RotaRetiradaRelatorio().gerar(f, usuario);
        ultimo = r;
        return r.tabela;
    }
}
