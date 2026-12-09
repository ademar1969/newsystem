package visao;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;
import estoque.VendaEquipamentoSync;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * PRODUTOS CONTROLADOS "on-line", em formato de ícones (para o Monitor em Tempo Real).
 *
 *   VERDE    = unidade disponível na empresa
 *   VERMELHO = unidade com cliente (mostra o cliente e há quantos dias está fora)
 *   AMARELO  = produto controlado sem nenhuma unidade cadastrada
 *
 * Atualiza sozinho a cada 20 segundos (e ao voltar para a aba).
 * Duplo clique no ícone abre o Controle de Equipamentos já no produto.
 *
 * Uso:  painel.add(new PainelProdutosControlados(usuario), BorderLayout.CENTER);
 */
public class PainelProdutosControlados extends JPanel {

    private static final int SEGUNDOS_ATUALIZACAO = 20;
    /** Tamanho dos cartões/ícones: 0.70 = 30% menor que o original (205 x 150). */
    private static final float ESCALA = 0.70f;
    private static final int LARGURA_CARTAO = Math.round(205 * ESCALA);
    private static final int ALTURA_CARTAO = Math.round(150 * ESCALA);

    /** Medida original (pixels / pontos) já na escala dos cartões. */
    private static int esc(float v) { return Math.max(1, Math.round(v * ESCALA)); }

    /** Fonte dos cartões na escala, sem ficar ilegível (mínimo 8). */
    private static Font fonteCartao(int estilo, int tamanhoOriginal) {
        return new Font("SansSerif", estilo, Math.max(10, Math.round(tamanhoOriginal * ESCALA))); // 1.9.3: mínimo 10 (8 ficava ilegível)
    }

    private static final Color VERDE = new Color(28, 140, 60);
    private static final Color VERDE_FUNDO = new Color(232, 247, 236);
    private static final Color VERMELHO = new Color(190, 30, 45);
    private static final Color VERMELHO_FUNDO = new Color(253, 234, 236);
    private static final Color AZUL_FAB = new Color(25, 85, 175), AZUL_FAB_FUNDO = new Color(228, 238, 252); // 1.9.4: na fábrica
    private static final Color AMARELO = new Color(190, 130, 0);
    private static final Color AMARELO_FUNDO = new Color(255, 246, 214);
    private static final Color AZUL_ESCURO = new Color(10, 42, 74);
    private static final SimpleDateFormat FMT = new SimpleDateFormat("dd/MM/yyyy HH:mm");

    private final String usuario;
    private final JPanel grade = new JPanel();
    private final JLabel lblTotal = new JLabel();
    private final JLabel lblDisp = new JLabel();
    private final JLabel lblCli = new JLabel();
    /** 1.10.0: retiradas atrasadas (fundo laranja pulsando). */
    private final JLabel lblAtrasadas = new JLabel();
    private final List<JComponent> pulsando = new ArrayList<>();
    private final Timer pulso = new Timer(70, e -> pulsar());
    private int fasePulso;
    static final Color LARANJA_FORTE = new Color(255, 143, 0), LARANJA_CLARO = new Color(255, 224, 178);

    /** 0 = sem retirada marcada / no prazo; 1 = retirar hoje; 2 = retirada atrasada (nao devolvida no dia). */
    static int situacaoRetirada(Unidade u) {
        if (u == null || !u.comCliente() || u.dataRetirada == null) return 0;
        java.time.LocalDate r = u.dataRetirada.toLocalDate(), hoje = java.time.LocalDate.now();
        return r.isBefore(hoje) ? 2 : r.equals(hoje) ? 1 : 0;
    }

    private void pulsar() {
        if (pulsando.isEmpty()) { pulso.stop(); return; }
        fasePulso++;
        double t = (Math.sin(fasePulso * 0.18) + 1) / 2; // 0..1..0
        Color c = new Color((int) (255 + (LARANJA_FORTE.getRed() - 255) * t), (int) (255 + (LARANJA_FORTE.getGreen() - 255) * t),
                (int) (255 + (LARANJA_FORTE.getBlue() - 255) * t));
        for (JComponent j : pulsando) { j.setBackground(c); j.repaint(); }
    }
    private final JLabel lblFab = new JLabel();
    private final JLabel lblSem = new JLabel();
    private final JLabel lblHora = new JLabel(" ");
    private final JComboBox<String> cbFiltro =
            new JComboBox<>(new String[]{"Todos", "Com cliente", "Disponíveis", "Na fábrica"});
    private final Timer timer;
    private List<Unidade> ultimos = new ArrayList<>();
    private boolean carregando = false;

    public PainelProdutosControlados(String usuario) {
        this.usuario = usuario;
        setLayout(new BorderLayout(0, 4));
        setBackground(Color.WHITE);

        add(criarTopo(), BorderLayout.NORTH);

        grade.setBackground(Color.WHITE);
        grade.setBorder(new EmptyBorder(6, 6, 6, 6));
        grade.setLayout(new GridLayout(0, 3, 8, 8));

        JPanel envolve = new JPanel(new BorderLayout());
        envolve.setBackground(Color.WHITE);
        envolve.add(grade, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(envolve,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { ajustarColunas(scroll.getViewport().getWidth()); }
        });
        add(scroll, BorderLayout.CENTER);

        cbFiltro.addActionListener(e -> mostrar(ultimos));

        timer = new Timer(SEGUNDOS_ATUALIZACAO * 1000, e -> atualizar());
        timer.setInitialDelay(0);

        // liga o relógio só enquanto o painel está na tela
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) { timer.restart(); if (!pulsando.isEmpty()) pulso.start(); }
            else { timer.stop(); pulso.stop(); }
        });
    }

    // =========================================================================
    // TOPO: totais + filtro
    // =========================================================================
    private JPanel criarTopo() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(Color.WHITE);
        p.setBorder(new EmptyBorder(4, 6, 2, 6));

        JPanel totais = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 2));
        totais.setOpaque(false);
        Font f = new Font("SansSerif", Font.BOLD, 13);
        lblTotal.setFont(f);
        lblDisp.setFont(f);
        lblDisp.setForeground(VERDE);
        lblCli.setFont(f);
        lblCli.setForeground(VERMELHO);
        lblFab.setFont(f);
        lblFab.setForeground(AZUL_FAB);
        lblSem.setFont(f);
        lblSem.setForeground(AMARELO);
        totais.add(lblTotal);
        totais.add(lblDisp);
        totais.add(lblCli);
        lblAtrasadas.setFont(lblCli.getFont());
        lblAtrasadas.setForeground(new Color(230, 81, 0));
        totais.add(lblAtrasadas);
        totais.add(lblFab);
        totais.add(lblSem);

        JPanel direita = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        direita.setOpaque(false);
        direita.add(new JLabel("Mostrar:"));
        cbFiltro.setFont(new Font("SansSerif", Font.PLAIN, 12));
        direita.add(cbFiltro);
        JButton btn = new JButton("Atualizar");
        btn.setFont(new Font("SansSerif", Font.BOLD, 11));
        btn.addActionListener(e -> atualizar());
        direita.add(btn);

        lblHora.setFont(new Font("SansSerif", Font.ITALIC, 11));
        lblHora.setForeground(Color.GRAY);
        JPanel linha2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        linha2.setOpaque(false);
        linha2.add(lblHora);

        JPanel baixo = new JPanel(new BorderLayout());
        baixo.setOpaque(false);
        baixo.add(linha2, BorderLayout.WEST);
        baixo.add(direita, BorderLayout.EAST);
        p.add(totais, BorderLayout.NORTH);
        p.add(baixo, BorderLayout.SOUTH);
        return p;
    }

    private void ajustarColunas(int largura) {
        int cols = Math.max(1, (largura - 12) / (LARGURA_CARTAO + 8));
        GridLayout gl = (GridLayout) grade.getLayout();
        if (gl.getColumns() != cols) {
            gl.setColumns(cols);
            grade.revalidate();
        }
    }

    // =========================================================================
    // DADOS (em segundo plano, para não travar o monitor)
    // =========================================================================
    public void atualizar() {
        if (carregando) return;
        carregando = true;
        new SwingWorker<List<Unidade>, Void>() {
            @Override protected List<Unidade> doInBackground() throws Exception {
                new VendaEquipamentoSync(usuario).sincronizar(); // vendas novas viram "com cliente"
                EquipamentoRepository repo = new EquipamentoRepository(usuario);
                List<Unidade> lista = repo.listar(null, null, null);
                lista.addAll(repo.produtosSemUnidade(null));
                return lista;
            }

            @Override protected void done() {
                carregando = false;
                try {
                    mostrar(get());
                    lblHora.setText("Atualizado às " + new SimpleDateFormat("HH:mm:ss").format(new java.util.Date())
                            + "  •  a cada " + SEGUNDOS_ATUALIZACAO + "s  •  duplo clique abre o Controle");
                } catch (Exception e) {
                    lblHora.setText("Erro ao atualizar: " + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage()));
                }
            }
        }.execute();
    }

    /** Monta os ícones (público para poder ser chamado com uma lista pronta). */
    public void mostrar(List<Unidade> unidades) {
        ultimos = unidades;
        int disp = 0, cli = 0, sem = 0, fab = 0;
        for (Unidade u : unidades) {
            if (u.semUnidade()) sem++;
            else if (u.disponivel()) disp++;
            else if (u.comCliente()) cli++;
            else if (u.noFornecedor()) fab++;
        }
        lblTotal.setText("Unidades: " + (disp + cli + fab));
        lblDisp.setText("● Disponíveis: " + disp);
        lblCli.setText("● Com cliente: " + cli);
        int atras = 0;
        for (Unidade u : unidades) if (situacaoRetirada(u) == 2) atras++;
        lblAtrasadas.setText(atras > 0 ? "● Retirada atrasada: " + atras : "");
        lblFab.setText(fab > 0 ? "● Na fábrica: " + fab : "");
        lblSem.setText(sem > 0 ? "● Sem unidade: " + sem : "");

        List<Unidade> visiveis = new ArrayList<>();
        int filtro = cbFiltro.getSelectedIndex();
        for (Unidade u : unidades) {
            if (filtro == 1 && !u.comCliente()) continue;
            if (filtro == 2 && !u.disponivel()) continue;
            if (filtro == 3 && !u.noFornecedor()) continue;
            visiveis.add(u);
        }
        // em ordem de descrição, depois identificação
        visiveis.sort(Comparator.comparing((Unidade u) -> u.descricao == null ? "" : u.descricao)
                .thenComparing(u -> u.identificacao == null ? "" : u.identificacao));

        grade.removeAll();
        pulsando.clear();
        if (visiveis.isEmpty()) {
            JLabel vazio = new JLabel("Nenhum produto controlado para mostrar.", SwingConstants.CENTER);
            vazio.setForeground(Color.GRAY);
            vazio.setPreferredSize(new Dimension(LARGURA_CARTAO, esc(60)));
            grade.add(vazio);
        }
        for (Unidade u : visiveis) grade.add(new Cartao(u));
        grade.revalidate();
        grade.repaint();
        if (!pulsando.isEmpty() && isShowing()) pulso.start();
        else if (pulsando.isEmpty()) pulso.stop();
    }

    private void abrirControle(int controle) {
        ModuloEquipamentos tela = new ModuloEquipamentos(usuario, controle);
        tela.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { atualizar(); }
        });
        tela.setLocationRelativeTo(this);
        tela.setVisible(true);
    }

    // =========================================================================
    // CARTÃO (ícone de cada unidade)
    // =========================================================================
    private class Cartao extends JPanel {
        Cartao(Unidade u) {
            Color cor = u.semUnidade() ? AMARELO : u.disponivel() ? VERDE : u.noFornecedor() ? AZUL_FAB : VERMELHO;
            Color fundo = u.semUnidade() ? AMARELO_FUNDO : u.disponivel() ? VERDE_FUNDO : u.noFornecedor() ? AZUL_FAB_FUNDO : VERMELHO_FUNDO;
            String situacao = u.situacaoTexto();

            setLayout(new BorderLayout(0, 2));
            setBackground(Color.WHITE);
            setBorder(new CompoundBorder(new LineBorder(cor, 2, true), new EmptyBorder(0, 0, esc(4), 0)));
            setPreferredSize(new Dimension(LARGURA_CARTAO, ALTURA_CARTAO));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            // faixa superior: situação + identificação
            JPanel topo = new JPanel(new BorderLayout());
            topo.setBackground(fundo);
            topo.setBorder(new EmptyBorder(1, esc(6), 1, esc(6)));
            JLabel lSit = new JLabel(situacao);
            lSit.setFont(fonteCartao(Font.BOLD, 11));
            lSit.setForeground(cor);
            JLabel lId = new JLabel(u.semUnidade() ? "Cód. " + nvl(u.codigoProduto) : nvl(u.identificacao));
            lId.setFont(fonteCartao(Font.BOLD, 11));
            lId.setForeground(AZUL_ESCURO);
            topo.add(lSit, BorderLayout.WEST);
            topo.add(lId, BorderLayout.EAST);
            add(topo, BorderLayout.NORTH);

            // centro: ícone + descrição
            JPanel meio = new JPanel(new BorderLayout(esc(6), 0));
            meio.setOpaque(false);
            meio.setBorder(new EmptyBorder(1, esc(6), 0, esc(6)));
            JLabel icone = new JLabel(new IconeEquipamento(cor, fundo));
            icone.setVerticalAlignment(SwingConstants.TOP);
            meio.add(icone, BorderLayout.WEST);
            JLabel desc = new JLabel("<html><div style='width:" + esc(118) + "px'>" + html(nvl(u.descricao)) + "</div></html>");
            desc.setFont(fonteCartao(Font.BOLD, 11));
            desc.setForeground(new Color(30, 38, 50));
            desc.setVerticalAlignment(SwingConstants.TOP);
            meio.add(desc, BorderLayout.CENTER);
            add(meio, BorderLayout.CENTER);

            // rodapé: cliente e dias / "na empresa"
            JLabel rodape;
            if (u.comCliente()) {
                long dias = u.dataSaida == null ? 0
                        : TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - u.dataSaida.getTime());
                int sr = situacaoRetirada(u);
                String ret = "";
                if (u.dataRetirada != null) {
                    long atraso = java.time.temporal.ChronoUnit.DAYS.between(u.dataRetirada.toLocalDate(), java.time.LocalDate.now());
                    ret = "<br><span style='color:" + (sr == 2 ? "#5d1a00" : "#e65100") + "'><b>" + (sr == 2 ? "RETIRADA ATRASADA " + atraso + (atraso == 1 ? " dia" : " dias")
                            : sr == 1 ? "RETIRAR HOJE" : "retirar " + estoque.DatasEquipamento.fmt(u.dataRetirada)) + "</b></span>";
                }
                rodape = new JLabel("<html><center><b>" + html(nvl(u.clienteNome)) + "</b><br>"
                        + dias + (dias == 1 ? " dia" : " dias") + " fora"
                        + (u.pedido != null ? "  •  " + html(u.pedido) : "") + ret + "</center></html>", SwingConstants.CENTER);
                rodape.setForeground(Color.BLACK); // 1.9.4: dados do cliente em preto (a borda vermelha já indica "com cliente")
            } else if (u.noFornecedor()) { // 1.9.4: na fábrica / fornecedor
                long dias = u.dataFornecedor == null ? 0
                        : TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - u.dataFornecedor.getTime());
                rodape = new JLabel("<html><center><b>FÁBRICA: " + html(nvl(u.fornecedorNome)) + "</b><br>"
                        + dias + (dias == 1 ? " dia" : " dias") + " na fábrica</center></html>", SwingConstants.CENTER);
                rodape.setForeground(Color.BLACK);
            } else if (u.disponivel()) {
                rodape = new JLabel("<html><center><b>NA EMPRESA</b><br>pronta para locação</center></html>",
                        SwingConstants.CENTER);
                rodape.setForeground(VERDE);
            } else {
                rodape = new JLabel("<html><center><b>CADASTRAR UNIDADE</b><br>Controle de Equipamentos</center></html>",
                        SwingConstants.CENTER);
                rodape.setForeground(AMARELO);
            }
            // 1.9.3: nome do cliente / "NA EMPRESA" em negrito e maior (antes ficava ilegível)
            rodape.setFont(new Font("SansSerif", Font.BOLD, 12));
            add(rodape, BorderLayout.SOUTH);

            // dica com todos os dados
            StringBuilder dica = new StringBuilder("<html><b>").append(html(nvl(u.descricao))).append("</b><br>")
                    .append("Cód. Produto: ").append(html(nvl(u.codigoProduto)))
                    .append("  |  Controle: ").append(u.controle).append("<br>");
            if (!u.semUnidade()) dica.append("Unidade: ").append(html(nvl(u.identificacao))).append("<br>");
            if (u.placaAtivo != null && !u.placaAtivo.trim().isEmpty())
                dica.append("Placa de ativo: <b>").append(html(u.placaAtivo)).append("</b><br>");
            dica.append("Situação: ").append(situacao);
            if (u.comCliente()) {
                dica.append("<br>Cliente: ").append(html(nvl(u.clienteNome)));
                if (u.dataSaida != null) dica.append("<br>Saída: ").append(FMT.format(u.dataSaida));
                if (u.pedido != null) dica.append("<br>Pedido: ").append(html(u.pedido));
                if (u.dataEntrega != null) dica.append("<br>Entrega prevista: ").append(estoque.DatasEquipamento.fmt(u.dataEntrega));
                if (u.dataEvento != null) dica.append("<br>Evento: ").append(estoque.DatasEquipamento.fmt(u.dataEvento));
                if (u.dataRetirada != null) dica.append("<br><b>Retirada: ").append(estoque.DatasEquipamento.fmt(u.dataRetirada)).append("</b>");
                if (u.acompanha != null && !u.acompanha.trim().isEmpty()) dica.append("<br><i>").append(html(u.acompanha)).append("</i>");
            }
            if (u.noFornecedor()) {
                dica.append("<br>Fábrica / fornecedor: ").append(html(nvl(u.fornecedorNome)));
                if (u.dataFornecedor != null) dica.append("<br>Enviada em: ").append(FMT.format(u.dataFornecedor));
                if (u.pedido != null) dica.append("<br>Documento: ").append(html(u.pedido));
            }
            dica.append("<br><i>Duplo clique: abrir no Controle de Equipamentos</i></html>");
            setToolTipText(dica.toString());

            MouseAdapter clique = new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) abrirControle(u.controle);
                }
                @Override public void mouseEntered(MouseEvent e) { if (situacaoRetirada(u) != 2) setBackground(fundo); }
                @Override public void mouseExited(MouseEvent e) { if (situacaoRetirada(u) != 2) setBackground(situacaoRetirada(u) == 1 ? LARANJA_CLARO : Color.WHITE); }
            };
            // 1.10.0: nao devolvida no dia da retirada = fundo laranja pulsando; dia da retirada = laranja claro
            int sr = situacaoRetirada(u);
            if (sr == 2) { pulsando.add(this); setBorder(new CompoundBorder(new LineBorder(new Color(230, 81, 0), 3, true), new EmptyBorder(0, 0, esc(3), 0))); }
            else if (sr == 1) setBackground(LARANJA_CLARO);
            addMouseListener(clique);
            for (Component c : new Component[]{topo, meio, icone, desc, rodape}) {
                c.addMouseListener(clique);
                if (c instanceof JComponent) ((JComponent) c).setToolTipText(getToolTipText());
            }
        }
    }

    /** Ícone desenhado de uma chopeira/equipamento (sem arquivo de imagem). */
    private static class IconeEquipamento implements Icon {
        private final Color cor, fundo;

        IconeEquipamento(Color cor, Color fundo) {
            this.cor = cor;
            this.fundo = fundo;
        }

        @Override public int getIconWidth() { return esc(50); }
        @Override public int getIconHeight() { return esc(56); }

        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, y);
            g.scale(ESCALA, ESCALA);   // desenho original (50 x 56) reduzido na mesma escala dos cartões

            // corpo
            g.setColor(fundo);
            g.fill(new RoundRectangle2D.Float(4, 4, 34, 40, 8, 8));
            g.setColor(cor);
            g.setStroke(new BasicStroke(2.2f));
            g.draw(new RoundRectangle2D.Float(4, 4, 34, 40, 8, 8));
            // painel / grade de refrigeração
            g.setStroke(new BasicStroke(1.4f));
            for (int i = 0; i < 3; i++) g.drawLine(10, 14 + i * 6, 32, 14 + i * 6);
            // torneira
            g.setStroke(new BasicStroke(2.4f));
            g.drawLine(38, 12, 45, 12);
            g.drawLine(45, 12, 45, 20);
            g.fillRoundRect(42, 5, 6, 8, 3, 3);
            // gota
            g.fillOval(43, 23, 4, 5);
            // bandeja
            g.fillRoundRect(36, 34, 13, 4, 2, 2);
            // pés
            g.fillRect(8, 44, 5, 5);
            g.fillRect(29, 44, 5, 5);
            // base
            g.drawLine(2, 51, 48, 51);
            g.dispose();
        }
    }

    // =========================================================================
    // INSTALAÇÃO NO MONITOR EM TEMPO REAL (sem precisar alterar o Monitor)
    // =========================================================================
    /**
     * Procura, dentro da tela do Monitor, a área "PRODUTOS CONTROLADOS (EM BREVE)"
     * e troca o conteúdo "Área reservada..." por este painel de ícones.
     *
     * @param tela o MonitorVendasTempoReal (JFrame/JDialog/JPanel)
     * @return true se encontrou a área e instalou
     */
    public static boolean instalarNoMonitor(Object tela, String usuario) {
        Container raiz = tela instanceof RootPaneContainer ? ((RootPaneContainer) tela).getContentPane()
                : tela instanceof Container ? (Container) tela : null;
        if (raiz == null) return false;

        JComponent area = procurarArea(raiz);
        if (area == null) {
            System.err.println("[Equipamentos] Área 'PRODUTOS CONTROLADOS' não encontrada no Monitor.");
            return false;
        }
        trocarTitulo(area.getBorder());
        area.removeAll();
        area.setLayout(new BorderLayout());
        area.add(new PainelProdutosControlados(usuario), BorderLayout.CENTER);
        area.revalidate();
        area.repaint();
        return true;
    }

    /** Componente cuja borda tem o título "PRODUTOS CONTROLADOS". */
    private static JComponent procurarArea(Container c) {
        if (c instanceof JComponent && tituloContem(((JComponent) c).getBorder())) return (JComponent) c;
        for (Component filho : c.getComponents()) {
            if (filho instanceof Container) {
                JComponent achou = procurarArea((Container) filho);
                if (achou != null) return achou;
            }
        }
        return null;
    }

    private static boolean tituloContem(javax.swing.border.Border b) {
        if (b instanceof javax.swing.border.TitledBorder) {
            String t = ((javax.swing.border.TitledBorder) b).getTitle();
            return t != null && t.toUpperCase().contains("PRODUTOS CONTROLADOS");
        }
        if (b instanceof CompoundBorder) {
            return tituloContem(((CompoundBorder) b).getOutsideBorder())
                    || tituloContem(((CompoundBorder) b).getInsideBorder());
        }
        return false;
    }

    private static void trocarTitulo(javax.swing.border.Border b) {
        if (b instanceof javax.swing.border.TitledBorder) {
            javax.swing.border.TitledBorder tb = (javax.swing.border.TitledBorder) b;
            if (tb.getTitle() != null) tb.setTitle(tb.getTitle().replace("(EM BREVE)", "").trim());
        } else if (b instanceof CompoundBorder) {
            trocarTitulo(((CompoundBorder) b).getOutsideBorder());
            trocarTitulo(((CompoundBorder) b).getInsideBorder());
        }
    }

    private static String nvl(String s) { return s == null ? "" : s; }

    private static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
