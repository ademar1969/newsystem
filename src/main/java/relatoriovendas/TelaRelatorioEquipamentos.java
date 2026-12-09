package relatoriovendas;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 1.9.4 - Menu: Controle de Equipamentos > Relatório de Equipamentos
 * Situação ATUAL das unidades controladas (chopeiras etc.):
 *  - Sintético: por equipamento, total de unidades, disponíveis e com cliente;
 *  - Analítico: unidade a unidade, com placa de ativo, cliente, data de saída e dias fora.
 * O período filtra só as SAÍDAS (com cliente) no analítico; deixe o período largo para ver todas.
 */
public class TelaRelatorioEquipamentos extends PainelRelatorio {

    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private JComboBox<String> cbSituacao;
    private JTextField txtCliente;
    private JCheckBox chkPeriodo;

    public TelaRelatorioEquipamentos(String usuario) {
        super(usuario, "Relatório de Equipamentos (Produtos Controlados)",
                "Unidades por equipamento: disponíveis na empresa e com cliente, com placa de ativo, data de saída e dias fora.");
        rbSintetico.setText("Sintético (total por equipamento)");
        rbAnalitico.setText("Analítico (unidade a unidade)");
        rbAnalitico.setSelected(true);
        txtIni.setText("01/01/2000"); // por padrão, todas as saídas
    }

    @Override protected int montarFiltros(JPanel p, GridBagConstraints c, int linha) {
        cbSituacao = new JComboBox<>(new String[]{"Todas", "Disponíveis (na empresa)", "Com cliente", "Na fábrica / fornecedor"});
        txtCliente = new JTextField(22);
        txtCliente.setToolTipText("Parte do nome do cliente (vazio = todos)");
        chkPeriodo = new JCheckBox("Usar o período só para a data de SAÍDA das unidades com cliente", false);
        JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        l1.add(cbSituacao);
        l1.add(new JLabel("   Cliente:"));
        l1.add(txtCliente);
        c.gridx = 0; c.gridy = linha; p.add(new JLabel("Situação:"), c);
        c.gridx = 1; p.add(l1, c);
        c.gridx = 1; c.gridy = linha + 1; p.add(chkPeriodo, c);
        return linha + 2;
    }

    @Override protected RelatorioTabela montar(LocalDate ini, LocalDate fim, boolean analitico) throws Exception {
        String status = cbSituacao.getSelectedIndex() == 1 ? EquipamentoRepository.DISPONIVEL
                : cbSituacao.getSelectedIndex() == 2 ? EquipamentoRepository.EM_CLIENTE
                : cbSituacao.getSelectedIndex() == 3 ? EquipamentoRepository.NO_FORNECEDOR : null;
        String cliente = txtCliente.getText().trim();
        List<Unidade> todas = new EquipamentoRepository(usuario).listar(null, status, cliente.isEmpty() ? null : cliente);
        if (chkPeriodo.isSelected()) {
            List<Unidade> f = new ArrayList<>();
            for (Unidade u : todas) {
                if (!u.comCliente()) { f.add(u); continue; }
                if (u.dataSaida == null) continue;
                LocalDate d = new java.sql.Date(u.dataSaida.getTime()).toLocalDate();
                if (!d.isBefore(ini) && !d.isAfter(fim)) f.add(u);
            }
            todas = f;
        }

        RelatorioTabela r = new RelatorioTabela();
        r.titulo = "Relatório de Equipamentos (Produtos Controlados)";
        r.subtitulo = analitico ? "Analítico - unidade a unidade" : "Sintético - total por equipamento";
        r.nomeArquivo = "Relatorio_Equipamentos";
        r.filtros.add("Situação: " + cbSituacao.getSelectedItem());
        if (!cliente.isEmpty()) r.filtros.add("Cliente: " + cliente);
        if (chkPeriodo.isSelected()) r.filtros.add("Saídas de " + ini.format(DIA) + " a " + fim.format(DIA));

        int disp = 0, fora = 0, fab = 0;
        for (Unidade u : todas) { if (u.comCliente()) fora++; else if (u.disponivel()) disp++; else if (u.noFornecedor()) fab++; }

        if (!analitico) {
            // ex.: BARRIL 5L / 10L / 20L / 30L / 50L, CHOPEIRA, CILINDRO CO2 2KG ... cada um com as quantidades
            r.coluna("Cód. Produto", 11, false).coluna("Equipamento", 42, false).coluna("Unidades", 10, true)
                    .coluna("Na empresa", 11, true).coluna("Com cliente", 11, true).coluna("Na fábrica", 11, true);
            Map<Integer, int[]> porProduto = new LinkedHashMap<>();
            Map<Integer, Unidade> exemplo = new HashMap<>();
            for (Unidade u : todas) {
                int[] t = porProduto.computeIfAbsent(u.controle, k -> new int[4]);
                t[0]++;
                if (u.disponivel()) t[1]++; else if (u.comCliente()) t[2]++; else if (u.noFornecedor()) t[3]++;
                exemplo.putIfAbsent(u.controle, u);
            }
            for (Map.Entry<Integer, int[]> e : porProduto.entrySet()) {
                Unidade u = exemplo.get(e.getKey());
                int[] t = e.getValue();
                RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, RelatorioTabela.nv(u.codigoProduto), nomeEquipamento(u),
                        String.valueOf(t[0]), String.valueOf(t[1]), String.valueOf(t[2]), String.valueOf(t[3]));
                l.alerta = t[1] == 0; // nenhuma na empresa
            }
            r.linha(RelatorioTabela.Tipo.TOTAL, "", "TOTAL", String.valueOf(todas.size()), String.valueOf(disp),
                    String.valueOf(fora), String.valueOf(fab));
            r.notas.add("Linhas destacadas: nenhuma unidade na empresa.");
        } else {
            r.coluna("Identificação", 12, false).coluna("Placa Ativo", 11, false).coluna("Situação", 11, false)
                    .coluna("Cliente / fábrica", 30, false).coluna("Saída", 9, false).coluna("Dias fora", 8, true)
                    .coluna("Pedido", 8, false).coluna("Observação", 20, false);
            Map<Integer, List<Unidade>> grupos = new LinkedHashMap<>(); // agrupa pelo produto (controle)
            for (Unidade u : todas) grupos.computeIfAbsent(u.controle, k -> new ArrayList<>()).add(u);
            for (Map.Entry<Integer, List<Unidade>> g : grupos.entrySet()) {
                int gd = 0, gf = 0, gb = 0;
                Unidade p0 = g.getValue().get(0);
                String cod = RelatorioTabela.nv(p0.codigoProduto);
                r.grupo((cod.isEmpty() ? "" : cod + " - ") + nomeEquipamento(p0));
                for (Unidade u : g.getValue()) {
                    java.sql.Timestamp saida = u.comCliente() ? u.dataSaida : u.noFornecedor() ? u.dataFornecedor : null;
                    long dias = saida != null ? TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - saida.getTime()) : -1;
                    String onde = u.comCliente() ? RelatorioTabela.nv(u.clienteNome)
                            : u.noFornecedor() ? "FÁBRICA: " + RelatorioTabela.nv(u.fornecedorNome) : "na empresa";
                    RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, RelatorioTabela.nv(u.identificacao),
                            RelatorioTabela.nv(u.placaAtivo), u.situacaoTexto(), onde,
                            saida != null ? DATA.format(saida) : "",
                            dias >= 0 ? String.valueOf(dias) : "", RelatorioTabela.nv(u.pedido), RelatorioTabela.nv(u.obs));
                    l.alerta = dias > 30; // mais de 30 dias fora
                    if (u.comCliente()) gf++; else if (u.noFornecedor()) gb++; else gd++;
                }
                r.linha(RelatorioTabela.Tipo.SUBTOTAL, "Subtotal", "", g.getValue().size() + " un.",
                        gd + " na empresa / " + gf + " c/ cliente / " + gb + " na fábrica");
            }
            r.notas.add("Linhas destacadas: mais de 30 dias fora (com o cliente ou na fábrica).");
        }
        Set<Integer> produtos = new HashSet<>();
        for (Unidade u : todas) produtos.add(u.controle);
        r.resumo.add(new String[]{"Equipamentos (produtos)", String.valueOf(produtos.size())});
        r.resumo.add(new String[]{"Unidades", String.valueOf(todas.size())});
        r.resumo.add(new String[]{"Disponíveis (na empresa)", String.valueOf(disp)});
        r.resumo.add(new String[]{"Com cliente", String.valueOf(fora)});
        r.resumo.add(new String[]{"Na fábrica / fornecedor", String.valueOf(fab)});
        return r;
    }

    /** Descrição do produto; se o cadastro estiver sem descrição, mostra o controle. */
    private static String nomeEquipamento(Unidade u) {
        String d = RelatorioTabela.nv(u.descricao);
        return d.isEmpty() ? "Produto controle " + u.controle : d;
    }
}
