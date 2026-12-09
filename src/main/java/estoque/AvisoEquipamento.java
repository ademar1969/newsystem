package estoque;

import javax.swing.JOptionPane;
import java.awt.Component;
import java.text.SimpleDateFormat;
import java.util.List;

/**
 * Verifica, antes de vender/enviar, se o equipamento (chopeira etc.) tem unidade livre.
 * Se todas estiverem locadas, mostra para quem está cada uma e BLOQUEIA.
 *
 * Uso no PDV, antes de incluir o item na venda:
 *
 *     if (!estoque.AvisoEquipamento.podeVender(this, codProduto, quantidade, usuario)) {
 *         return; // não inclui o item
 *     }
 *
 * Para produtos que não são "controlados por unidade" retorna sempre true, sem mostrar nada.
 */
public final class AvisoEquipamento {

    private static final SimpleDateFormat FMT = new SimpleDateFormat("dd/MM/yyyy");

    private AvisoEquipamento() {}

    /** 1.10.0: o produto e controlado por unidade (chopeira...)? Na duvida, false. */
    public static boolean controlado(int controle) {
        try {
            return ProdutoComplementoRepository.carregar(controle).controlaUnidades;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 1.10.0: na venda, ao escolher o equipamento: pergunta entrega / evento / retirada (tudo opcional).
     * Devolve {entrega, evento, retirada} (podem ser null) ou null se clicou em "Pular".
     */
    public static java.time.LocalDate[] perguntarAgenda(Component tela, int controle, String descricao, String cliente) {
        return perguntarAgenda(tela, controle, descricao, cliente, "");
    }

    /** kit = texto da ficha ("ACOMPANHA: ...") mostrado na tela; o peso do CO2 sai pelos litros quando a venda for gravada. */
    public static java.time.LocalDate[] perguntarAgenda(Component tela, int controle, String descricao, String cliente, String kit) {
        Escolha e = perguntarAgendaEUnidades(tela, controle, descricao, cliente, kit, null);
        return e == null ? null : e.datas;
    }

    /** 1.10.0: resposta da tela da chopeira na venda: datas e as unidades escolhidas (verdes). */
    public static class Escolha {
        public java.time.LocalDate[] datas;
        public final List<Integer> unidades = new java.util.ArrayList<>();
        public String identificacoes = "";
    }

    static final java.awt.Color VERDE_FUNDO = new java.awt.Color(200, 240, 205), VERDE_TXT = new java.awt.Color(27, 94, 32),
            LARANJA_FUNDO = new java.awt.Color(255, 224, 178), LARANJA_TXT = new java.awt.Color(191, 54, 12);

    /**
     * 1.10.0: tela da chopeira na venda - datas (opcionais) + as unidades do equipamento: VERDE = disponivel (pode
     * escolher qual vai), LARANJA = com cliente. Sem escolher, o sistema pega a primeira disponivel. null = Pular.
     */
    public static Escolha perguntarAgendaEUnidades(Component tela, int controle, String descricao, String cliente, String kit,
                                                  List<EquipamentoRepository.Unidade> unidades) {
        PainelAgendaEquipamento p = new PainelAgendaEquipamento();
        javax.swing.JPanel raiz = new javax.swing.JPanel(new java.awt.BorderLayout(6, 6));
        String t = (descricao == null || descricao.trim().isEmpty() ? "Produto " + controle : controle + " - " + descricao.trim())
                + (cliente == null || cliente.trim().isEmpty() ? "" : "  →  " + cliente.trim());
        javax.swing.JLabel l = new javax.swing.JLabel("<html><div style='width:560px'><b>" + t.replace("&", "&amp;").replace("<", "&lt;") + "</b><br>"
                + "<i>Opcional: preencha se já souber. As datas vão para o Calendário de Equipamentos quando a venda for gravada.</i>"
                + (kit == null || kit.isEmpty() ? "<br><span style='color:#795548'>Sem ficha / kit cadastrada para este equipamento (Estoque &gt; Ficha / Kit dos Equipamentos).</span>"
                : "<br><span style='color:#2e7d32'><b>Vai junto:</b> " + kit.replace("ACOMPANHA: ", "").replace("&", "&amp;").replace("<", "&lt;")
                        + " <i>(CO2 pelo total de litros do pedido)</i></span>") + "</div></html>");
        raiz.add(l, java.awt.BorderLayout.NORTH);
        raiz.add(p, java.awt.BorderLayout.CENTER);
        javax.swing.JList<EquipamentoRepository.Unidade> lista = null;
        if (unidades != null && !unidades.isEmpty()) {
            lista = listaUnidades(unidades);
            int verdes = 0, laranjas = 0;
            for (EquipamentoRepository.Unidade u : unidades) { if (u.disponivel()) verdes++; else if (u.comCliente()) laranjas++; }
            javax.swing.JPanel pu = new javax.swing.JPanel(new java.awt.BorderLayout(4, 4));
            pu.setBorder(javax.swing.BorderFactory.createTitledBorder("Equipamentos: " + verdes + " disponível(is) (verde), "
                    + laranjas + " com cliente (laranja) - clique no VERDE para escolher qual vai (opcional)"));
            javax.swing.JScrollPane sp = new javax.swing.JScrollPane(lista);
            sp.setPreferredSize(new java.awt.Dimension(600, Math.min(190, 26 + unidades.size() * 24)));
            pu.add(sp, java.awt.BorderLayout.CENTER);
            pu.add(new javax.swing.JLabel("<html><small>Sem escolher, o sistema manda a primeira disponível. "
                    + "Ctrl + clique escolhe mais de uma.</small></html>"), java.awt.BorderLayout.SOUTH);
            raiz.add(pu, java.awt.BorderLayout.SOUTH);
        }
        Object[] botoes = {"OK", "Pular"};
        while (true) {
            int op = JOptionPane.showOptionDialog(tela, raiz, "Equipamento na venda (unidade e agenda)",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, botoes, botoes[0]);
            if (op != 0) return null;
            String erro = p.validar();
            if (erro != null) { JOptionPane.showMessageDialog(tela, erro, "Agenda", JOptionPane.WARNING_MESSAGE); continue; }
            Escolha e = new Escolha();
            e.datas = new java.time.LocalDate[]{p.getEntrega(), p.getEvento(), p.getRetirada()};
            if (lista != null) {
                List<String> ids = new java.util.ArrayList<>();
                boolean invalida = false;
                for (EquipamentoRepository.Unidade u : lista.getSelectedValuesList()) {
                    if (!u.disponivel()) { invalida = true; continue; }
                    e.unidades.add(u.id);
                    ids.add(u.identificacao);
                }
                if (invalida) {
                    JOptionPane.showMessageDialog(tela, "Só dá para escolher equipamento VERDE (disponível na empresa).\n"
                            + "Os laranjas já estão com cliente.", "Equipamento", JOptionPane.WARNING_MESSAGE);
                    continue;
                }
                e.identificacoes = String.join(", ", ids);
            }
            return e;
        }
    }

    /** Lista colorida das unidades: verde = disponivel, laranja = com cliente, cinza = fabrica / outro. */
    static javax.swing.JList<EquipamentoRepository.Unidade> listaUnidades(List<EquipamentoRepository.Unidade> unidades) {
        List<EquipamentoRepository.Unidade> ord = new java.util.ArrayList<>(unidades);
        ord.sort(java.util.Comparator.comparingInt((EquipamentoRepository.Unidade u) -> u.disponivel() ? 0 : u.comCliente() ? 1 : 2)
                .thenComparing(u -> u.identificacao == null ? "" : u.identificacao));
        javax.swing.JList<EquipamentoRepository.Unidade> l = new javax.swing.JList<>(ord.toArray(new EquipamentoRepository.Unidade[0]));
        l.setSelectionMode(javax.swing.ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        l.setFixedCellHeight(24);
        l.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> li, Object v, int i, boolean s, boolean f) {
                EquipamentoRepository.Unidade u = (EquipamentoRepository.Unidade) v;
                String txt;
                if (u.disponivel()) txt = "● " + u.identificacao + "   DISPONÍVEL (na empresa)" + placa(u);
                else if (u.comCliente()) {
                    long dias = u.dataSaida == null ? 0 : java.time.temporal.ChronoUnit.DAYS.between(
                            u.dataSaida.toLocalDateTime().toLocalDate(), java.time.LocalDate.now());
                    txt = "● " + u.identificacao + "   COM CLIENTE: " + (u.clienteNome == null ? "" : u.clienteNome.trim())
                            + "  (" + dias + (dias == 1 ? " dia" : " dias") + ")"
                            + (u.dataRetirada == null ? "" : "  retirar " + DatasEquipamento.fmt(u.dataRetirada)) + placa(u);
                } else txt = "● " + u.identificacao + "   " + u.situacaoTexto() + placa(u);
                java.awt.Component c = super.getListCellRendererComponent(li, txt, i, s, f);
                if (!s) {
                    c.setBackground(u.disponivel() ? VERDE_FUNDO : u.comCliente() ? LARANJA_FUNDO : new java.awt.Color(230, 230, 230));
                    c.setForeground(u.disponivel() ? VERDE_TXT : u.comCliente() ? LARANJA_TXT : java.awt.Color.DARK_GRAY);
                } else if (!u.disponivel()) {
                    c.setBackground(new java.awt.Color(239, 154, 154));
                }
                setFont(getFont().deriveFont(java.awt.Font.BOLD));
                return c;
            }
        });
        return l;
    }

    private static String placa(EquipamentoRepository.Unidade u) {
        return u.placaAtivo == null || u.placaAtivo.trim().isEmpty() ? "" : "   placa " + u.placaAtivo.trim();
    }

    public static boolean podeVender(Component tela, int controle, double quantidade, String usuario) {
        // 1) É produto controlado? Se não for (ou se nem der para saber), a venda segue normal.
        ProdutoComplementoRepository.Complemento comp;
        try {
            comp = ProdutoComplementoRepository.carregar(controle);
        } catch (Exception e) {
            System.err.println("[Equipamentos] Não foi possível ler o cadastro do produto " + controle + ": " + e.getMessage());
            return true;
        }
        if (!comp.controlaUnidades) return true;

        // 2) Produto CONTROLADO: só libera se houver unidade DISPONÍVEL (que está na empresa).
        try {
            // processa vendas já fechadas que ainda não viraram "com cliente"
            new VendaEquipamentoSync(usuario).sincronizar();

            EquipamentoRepository repo = new EquipamentoRepository(usuario);
            List<EquipamentoRepository.Unidade> unidades = repo.listar(controle, null, null);
            int disponiveis = 0;
            for (EquipamentoRepository.Unidade u : unidades) if (u.disponivel()) disponiveis++;

            int pedidas = (int) Math.ceil(quantidade - 0.0001);
            if (pedidas <= disponiveis) return true;

            String descricao = unidades.isEmpty() || unidades.get(0).descricao == null
                    ? "Produto " + controle : unidades.get(0).descricao.trim();

            StringBuilder msg = new StringBuilder();
            msg.append(descricao).append("\n\n");
            msg.append("PRODUTO CONTROLADO - não há unidade disponível para esta venda.\n\n");
            if (unidades.isEmpty()) {
                msg.append("Nenhuma unidade deste equipamento está cadastrada no Controle de Equipamentos.\n");
            } else {
                msg.append("Disponíveis: ").append(disponiveis).append("   |   Pedido: ").append(pedidas).append("\n\n");
                msg.append(descreverLocadas(unidades));
                msg.append("\nO equipamento só é liberado depois que VOLTAR\n")
                        .append("(registrar a devolução no Controle de Equipamentos).\n");
            }
            msg.append("\nO item NÃO foi incluído.");

            JOptionPane.showMessageDialog(tela, msg.toString(), "Equipamento indisponível", JOptionPane.WARNING_MESSAGE);
            return false;
        } catch (Exception e) {
            // produto controlado e não foi possível conferir: NÃO libera
            JOptionPane.showMessageDialog(tela,
                    "Produto controlado: não foi possível conferir se há unidade disponível.\n\n"
                            + e.getMessage() + "\n\nO item NÃO foi incluído.",
                    "Controle de Equipamentos", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    /** Linhas "942557-001 -> locada para FULANO desde 25/09/2026 (PED 123)". */
    public static String descreverLocadas(List<EquipamentoRepository.Unidade> unidades) {
        StringBuilder sb = new StringBuilder();
        for (EquipamentoRepository.Unidade u : unidades) {
            if (!u.comCliente()) continue;
            sb.append("• ").append(u.identificacao).append("  →  locada para ").append(u.clienteNome);
            if (u.dataSaida != null) sb.append(" desde ").append(FMT.format(u.dataSaida));
            if (u.pedido != null && !u.pedido.isEmpty()) sb.append(" (").append(u.pedido).append(")");
            sb.append("\n");
        }
        return sb.toString();
    }
}
