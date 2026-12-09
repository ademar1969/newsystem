package etiqueta;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Collections;

/**
 * Configuracao da etiqueta: campos, formato, impressora, tamanho (largura x altura em mm), margens,
 * impressao de teste e teste de medida. Usado na subaba "Impressora" do modulo de Etiquetas e na janela
 * "Configurar etiqueta" da Entrada de NF-e. Salva em config/etiqueta.properties.
 */
public class PainelConfigEtiqueta extends JPanel {

    public static final int ESCPOS = 0, ZPL = 1, WINDOWS = 2;

    private final ConfigEtiqueta cfg;
    private final ImpressoraEtiqueta.Dados exemplo;
    private final Runnable aoSalvar;

    private final JCheckBox chkDesc = new JCheckBox("Descrição");
    private final JCheckBox chkCodigo = new JCheckBox("Código do produto (codigo_produto)");
    private final JCheckBox chkControle = new JCheckBox("Controle");
    private final JCheckBox chkLocal = new JCheckBox("Localização (armazém / corredor / prateleira / posição)");
    private final JCheckBox chkBarras = new JCheckBox("Código de barras (CODE 128 do código do produto)");
    private final JCheckBox chkGrande = new JCheckBox("Descrição em letra grande");
    private final JSpinner spLinhas = new JSpinner(new SpinnerNumberModel(2, 1, 3, 1));

    private final JComboBox<String> cbFormato = new JComboBox<>(new String[]{
            "ESC/POS - impressora térmica de cupom (bobina)",
            "ZPL - impressora de etiquetas (Zebra / Elgin / Argox em modo ZPL)",
            "Driver do Windows - qualquer impressora instalada (etiqueta ou comum)"});
    private final JComboBox<String> cbConexao = new JComboBox<>(new String[]{
            "A mesma impressora térmica do sistema", "Outra impressora instalada no Windows", "Impressora de rede (IP)"});
    private final JComboBox<String> cbImpressora = new JComboBox<>();
    private final JTextField txtIp = new JTextField(14);
    private final JSpinner spPorta = new JSpinner(new SpinnerNumberModel(9100, 1, 65535, 1));

    private final JComboBox<String> cbCorte = new JComboBox<>(new String[]{
            "Não cortar", "Cortar no fim da impressão", "Cortar depois de cada etiqueta (ou de cada linha)"});
    private final JSpinner spPorLinha = new JSpinner(new SpinnerNumberModel(1, 1, 6, 1));
    private final JSpinner spEspacoCol = new JSpinner(new SpinnerNumberModel(2.0, 0.0, 30.0, 0.5));
    private final JComboBox<String> cbSensor = new JComboBox<>(new String[]{
            "Espaço entre etiquetas (gap) - o mais comum", "Marca preta no verso", "Papel contínuo (sem espaço)"});
    private final JSpinner spDistancia = new JSpinner(new SpinnerNumberModel(3.0, 0.0, 40.0, 0.5));
    private final JButton btnCalibrar = new JButton("Medir automático (calibrar sensor)");
    private final JComboBox<String> cbBarras = new JComboBox<>(new String[]{"NATIVO", "IMAGEM"});
    private final JSpinner spLarg = new JSpinner(new SpinnerNumberModel(50, 10, 220, 1));
    private final JSpinner spAlt = new JSpinner(new SpinnerNumberModel(30, 10, 300, 1));
    private final JComboBox<Integer> cbDpi = new JComboBox<>(new Integer[]{203, 300, 600});
    private final JSpinner spMx = new JSpinner(new SpinnerNumberModel(16, 0, 400, 1));
    private final JSpinner spMy = new JSpinner(new SpinnerNumberModel(12, 0, 400, 1));
    private final JLabel lblTamanho = new JLabel(" ");
    private final JLabel lblReducao = new JLabel(" ");
    private int colunasAvisadas = 1;

    private final PreviaEtiqueta previa;
    private boolean carregando;

    /**
     * @param cfg      configuracao que a tela edita (Salvar grava nela e no arquivo)
     * @param exemplo  etiqueta usada na previa e no "Imprimir teste" (null = um produto de exemplo)
     * @param aoSalvar chamado depois de salvar (pode ser null)
     */
    public PainelConfigEtiqueta(ConfigEtiqueta cfg, ImpressoraEtiqueta.Dados exemplo, Runnable aoSalvar) {
        super(new BorderLayout(8, 8));
        this.cfg = cfg;
        this.aoSalvar = aoSalvar;
        this.exemplo = exemplo != null ? exemplo
                : new ImpressoraEtiqueta.Dados("PARAFUSO SEXTAVADO 1/4 X 2 ZINCADO", 12345, 678, "Arm 1 / Corr 03 / Prat 2 / Pos 05", 1);
        this.previa = new PreviaEtiqueta(cfg);
        setBorder(new EmptyBorder(8, 10, 8, 10));

        for (javax.print.PrintService ps : javax.print.PrintServiceLookup.lookupPrintServices(null, null)) {
            cbImpressora.addItem(ps.getName());
        }
        cbImpressora.setEditable(true);

        JPanel campos = new JPanel(new GridLayout(0, 1, 0, 1));
        campos.setBorder(BorderFactory.createTitledBorder("Campos da etiqueta de produto"));
        for (JComponent c : new JComponent[]{chkDesc, chkCodigo, chkControle, chkLocal, chkBarras, chkGrande}) campos.add(c);
        JPanel linhas = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        linhas.add(new JLabel("Linhas da descrição:"));
        linhas.add(spLinhas);
        campos.add(linhas);

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 4, 2, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        JPanel imp = new JPanel(new GridBagLayout());
        imp.setBorder(BorderFactory.createTitledBorder("Impressora"));
        int y = 0;
        y = linha(imp, g, y, "Tipo:", cbFormato);
        y = linha(imp, g, y, "Enviar para:", cbConexao);
        y = linha(imp, g, y, "Impressora:", cbImpressora);
        JPanel rede = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        rede.add(txtIp);
        rede.add(new JLabel("porta"));
        rede.add(spPorta);
        linha(imp, g, y, "IP:", rede);

        JPanel tam = new JPanel(new GridBagLayout());
        tam.setBorder(BorderFactory.createTitledBorder("Medida da etiqueta"));
        JPanel med = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        med.add(new JLabel("Largura")); med.add(spLarg); med.add(new JLabel("mm    Altura")); med.add(spAlt); med.add(new JLabel("mm"));
        spLarg.setToolTipText("<html>Largura do ESPAÇO da etiqueta (do rolo).<br>Com 2 ou mais por linha, as etiquetas "
                + "são organizadas dentro dessa largura.</html>");
        int yt = 0;
        yt = linha(tam, g, yt, "Tamanho:", med);
        JPanel res = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        res.add(cbDpi); res.add(new JLabel("dpi (resolução da impressora: 203 é o mais comum)"));
        yt = linha(tam, g, yt, "Resolução:", res);
        JPanel mar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        mar.add(new JLabel("esquerda")); mar.add(spMx); mar.add(new JLabel("topo")); mar.add(spMy); mar.add(new JLabel("pontos"));
        mar.setToolTipText("Deslocamento do conteúdo em pontos da impressora (203 dpi: 8 pontos = 1 mm)");
        yt = linha(tam, g, yt, "Margens:", mar);
        lblTamanho.setForeground(new Color(0x55, 0x5B, 0x61));
        linha(tam, g, yt, "", lblTamanho);

        JPanel cort = new JPanel(new GridBagLayout());
        cort.setBorder(BorderFactory.createTitledBorder("Corte, colunas e distância entre etiquetas"));
        int yc = 0;
        yc = linha(cort, g, yc, "Corte:", cbCorte);
        cbCorte.setToolTipText("<html>Só para impressora com guilhotina.<br>Driver do Windows: \"cada etiqueta\" manda um trabalho "
                + "por linha;<br>deixe no driver o corte <b>ao final do trabalho/documento</b>.</html>");
        JPanel cols = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        cols.add(spPorLinha); cols.add(new JLabel("por linha     espaço entre elas")); cols.add(spEspacoCol); cols.add(new JLabel("mm"));
        cols.setToolTipText("Rolos com 2, 3 ou mais etiquetas lado a lado");
        yc = linha(cort, g, yc, "Etiquetas:", cols);
        lblReducao.setForeground(new Color(0xB3, 0x5C, 0x00));
        yc = linha(cort, g, yc, "", lblReducao);
        yc = linha(cort, g, yc, "Sensor:", cbSensor);
        JPanel dist = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        dist.add(spDistancia); dist.add(new JLabel("mm  (espaço de uma etiqueta até a próxima, medido com régua)"));
        yc = linha(cort, g, yc, "Distância:", dist);
        JButton btnDistancia = new JButton("Teste de distância (3 linhas com régua)");
        btnDistancia.setToolTipText("<html>Imprime 3 linhas de etiquetas com régua em mm e o número de cada uma.<br>"
                + "A borda tem que ficar na borda de todas as etiquetas; se for \"andando\", ajuste a altura,<br>"
                + "a distância e o sensor; se estiver toda deslocada, ajuste as margens.</html>");
        btnDistancia.addActionListener(e -> imprimirTeste(2));
        btnCalibrar.setToolTipText("<html>ZPL: a impressora puxa algumas etiquetas e mede sozinha o tamanho e o espaço entre elas.<br>"
                + "Driver do Windows: faça a calibração pelo utilitário/driver da impressora.</html>");
        btnCalibrar.addActionListener(e -> calibrar());
        JPanel bDist = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bDist.add(btnDistancia); bDist.add(btnCalibrar);
        linha(cort, g, yc, "", bDist);

        JPanel esc = new JPanel(new GridBagLayout());
        esc.setBorder(BorderFactory.createTitledBorder("Térmica de cupom (ESC/POS)"));
        linha(esc, g, 0, "Código de barras:", cbBarras);
        cbBarras.setToolTipText("IMAGEM: para impressoras que não imprimem código de barras pelo comando nativo");

        JPanel esquerda = new JPanel();
        esquerda.setLayout(new BoxLayout(esquerda, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[]{imp, tam, cort, campos, esc}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            esquerda.add(c);
        }

        previa.setPreferredSize(new Dimension(340, 240));
        JPanel dir = new JPanel(new BorderLayout(0, 6));
        dir.setBorder(BorderFactory.createTitledBorder("Prévia"));
        dir.add(previa, BorderLayout.CENTER);
        JLabel dica = new JLabel("<html><small>Primeiro imprima o <b>Teste de medida</b>: a moldura tem que sair inteira, "
                + "na borda da etiqueta. Se sair cortada ou deslocada, ajuste a medida e as margens.</small></html>");
        dir.add(dica, BorderLayout.SOUTH);

        JButton btnTeste = new JButton("Imprimir teste");
        JButton btnMedida = new JButton("Teste de medida (moldura)");
        JButton btnSalvar = new JButton("Salvar configuração");
        btnSalvar.setFont(btnSalvar.getFont().deriveFont(Font.BOLD));
        btnTeste.setToolTipText("Imprime 1 etiqueta de exemplo com a configuração da tela (sem precisar salvar)");
        btnMedida.setToolTipText("Imprime uma moldura no tamanho configurado para conferir largura, altura e margens");
        btnTeste.addActionListener(e -> imprimirTeste(0));
        btnMedida.addActionListener(e -> imprimirTeste(1));
        btnSalvar.addActionListener(e -> salvar());
        JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bts.add(btnMedida); bts.add(btnTeste); bts.add(btnSalvar);

        JScrollPane sp = new JScrollPane(esquerda);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        add(sp, BorderLayout.CENTER);
        add(dir, BorderLayout.EAST);
        add(bts, BorderLayout.SOUTH);

        for (JSpinner s : new JSpinner[]{spPorta, spMx, spMy}) s.setEditor(new JSpinner.NumberEditor(s, "#"));
        for (JSpinner s : new JSpinner[]{spEspacoCol, spDistancia}) s.setEditor(new JSpinner.NumberEditor(s, "0.#"));
        carregarTela();
        Runnable atualizar = () -> { if (carregando) return; lerTela(); habilitar(); previa.mostrar(cfg, this.exemplo); };
        colunasAvisadas = cfg.colunas();
        spPorLinha.addChangeListener(e -> SwingUtilities.invokeLater(this::avisarReducao));
        for (AbstractButton b : new AbstractButton[]{chkDesc, chkCodigo, chkControle, chkLocal, chkBarras, chkGrande}) {
            b.addActionListener(e -> atualizar.run());
        }
        for (JComboBox<?> c : new JComboBox<?>[]{cbFormato, cbConexao, cbBarras, cbDpi, cbCorte, cbSensor}) c.addActionListener(e -> atualizar.run());
        for (JSpinner s : new JSpinner[]{spLinhas, spLarg, spAlt, spMx, spMy, spPorLinha, spEspacoCol, spDistancia}) {
            s.addChangeListener(e -> atualizar.run());
        }
        atualizar.run();
    }

    private static int linha(JPanel p, GridBagConstraints g, int y, String rotulo, JComponent c) {
        g.gridx = 0; g.gridy = y; g.weightx = 0; g.gridwidth = 1;
        p.add(new JLabel(rotulo), g);
        g.gridx = 1; g.weightx = 1;
        p.add(c, g);
        return y + 1;
    }

    private void carregarTela() {
        carregando = true;
        chkDesc.setSelected(cfg.descricao);
        chkCodigo.setSelected(cfg.codigo);
        chkControle.setSelected(cfg.controle);
        chkLocal.setSelected(cfg.localizacao);
        chkBarras.setSelected(cfg.codigoBarras);
        chkGrande.setSelected(cfg.descricaoGrande);
        spLinhas.setValue(cfg.linhasDescricao);
        cbFormato.setSelectedIndex(cfg.grafico() ? WINDOWS : cfg.zpl() ? ZPL : ESCPOS);
        cbConexao.setSelectedIndex("SPOOLER".equals(cfg.conexao) ? 1 : "REDE".equals(cfg.conexao) ? 2 : 0);
        cbImpressora.setSelectedItem(cfg.impressora);
        txtIp.setText(cfg.ip);
        spPorta.setValue(cfg.porta);
        cbCorte.setSelectedIndex("NAO".equals(cfg.corte) ? 0 : "FIM".equals(cfg.corte) ? 1 : 2);
        spPorLinha.setValue(Math.max(1, Math.min(6, cfg.porLinha)));
        spEspacoCol.setValue(Math.min(30.0, cfg.espacoColunasMm));
        cbSensor.setSelectedIndex("MARCA".equals(cfg.sensor) ? 1 : cfg.continuo() ? 2 : 0);
        spDistancia.setValue(Math.min(40.0, cfg.distanciaMm));
        cbBarras.setSelectedItem(cfg.barrasModo);
        spLarg.setValue(Math.max(10, cfg.larguraMm));
        spAlt.setValue(Math.max(10, cfg.alturaMm));
        cbDpi.setSelectedItem(cfg.dpi);
        spMx.setValue(cfg.margemX);
        spMy.setValue(cfg.margemY);
        carregando = false;
    }

    private void lerTela() {
        cfg.descricao = chkDesc.isSelected();
        cfg.codigo = chkCodigo.isSelected();
        cfg.controle = chkControle.isSelected();
        cfg.localizacao = chkLocal.isSelected();
        cfg.codigoBarras = chkBarras.isSelected();
        cfg.descricaoGrande = chkGrande.isSelected();
        cfg.linhasDescricao = (Integer) spLinhas.getValue();
        int f = cbFormato.getSelectedIndex();
        cfg.formato = f == WINDOWS ? "WINDOWS" : f == ZPL ? "ZPL" : "ESCPOS";
        if (f == WINDOWS && cbConexao.getSelectedIndex() != 1) cbConexao.setSelectedIndex(1);
        cfg.conexao = cbConexao.getSelectedIndex() == 1 ? "SPOOLER" : cbConexao.getSelectedIndex() == 2 ? "REDE" : "MESMA";
        Object imp = cbImpressora.getEditor().getItem();
        cfg.impressora = imp == null ? "" : imp.toString().trim();
        cfg.ip = txtIp.getText().trim();
        cfg.porta = (Integer) spPorta.getValue();
        cfg.corte = cbCorte.getSelectedIndex() == 0 ? "NAO" : cbCorte.getSelectedIndex() == 1 ? "FIM" : "CADA";
        cfg.cortarCada = "CADA".equals(cfg.corte);
        cfg.porLinha = (Integer) spPorLinha.getValue();
        cfg.espacoColunasMm = ((Number) spEspacoCol.getValue()).doubleValue();
        cfg.sensor = cbSensor.getSelectedIndex() == 1 ? "MARCA" : cbSensor.getSelectedIndex() == 2 ? "CONTINUO" : "GAP";
        cfg.distanciaMm = ((Number) spDistancia.getValue()).doubleValue();
        cfg.barrasModo = (String) cbBarras.getSelectedItem();
        cfg.larguraMm = (Integer) spLarg.getValue();
        cfg.alturaMm = (Integer) spAlt.getValue();
        cfg.dpi = (Integer) cbDpi.getSelectedItem();
        cfg.margemX = (Integer) spMx.getValue();
        cfg.margemY = (Integer) spMy.getValue();
        double pmm = cfg.dpi / 25.4;
        lblTamanho.setText(String.format("<html><small>= %d x %d pontos; margens = %.1f mm e %.1f mm%s</small></html>",
                Math.round(cfg.larguraMm * pmm), Math.round(cfg.alturaMm * pmm), cfg.margemX / pmm, cfg.margemY / pmm,
                ""));
        lblReducao.setText(cfg.reduzida()
                ? String.format("<html><div style='width:360px'><b>Atenção:</b> %d etiquetas dentro dos %d mm: cada uma será "
                + "<b>ajustada / reduzida para %s x %d mm</b>.</div></html>", cfg.colunas(), cfg.larguraMm,
                ImpressoraEtiqueta.fmt(Math.round(cfg.larguraEtiquetaMm() * 10) / 10.0), cfg.alturaMm)
                : " ");
    }

    private void habilitar() {
        int f = cbFormato.getSelectedIndex();
        boolean tamanho = f != ESCPOS;
        for (JComponent c : new JComponent[]{spLarg, spAlt, cbDpi, spMx, spMy}) c.setEnabled(tamanho);
        cbBarras.setEnabled(f == ESCPOS);
        for (JComponent c : new JComponent[]{spPorLinha, spEspacoCol, cbSensor, spDistancia}) c.setEnabled(tamanho);
        spEspacoCol.setEnabled(tamanho && (Integer) spPorLinha.getValue() > 1);
        btnCalibrar.setEnabled(f != ESCPOS);
        cbConexao.setEnabled(f != WINDOWS);
        cbImpressora.setEnabled(cbConexao.getSelectedIndex() == 1);
        txtIp.setEnabled(cbConexao.getSelectedIndex() == 2);
        spPorta.setEnabled(cbConexao.getSelectedIndex() == 2);
    }

    /** Avisa quando passa a ter mais de uma etiqueta por linha (ou muda a quantidade): elas serao reduzidas. */
    private void avisarReducao() {
        if (carregando || cfg.colunas() == colunasAvisadas) return;
        colunasAvisadas = cfg.colunas();
        if (!cfg.reduzida() || !isShowing()) return;
        JOptionPane.showMessageDialog(this, cfg.avisoReducao(), "Etiquetas por linha", JOptionPane.WARNING_MESSAGE);
    }

    /** Mensagem do que falta ou null se estiver tudo certo. */
    public String validar() {
        lerTela();
        if (!cfg.descricao && !cfg.codigo && !cfg.controle && !cfg.localizacao && !cfg.codigoBarras)
            return "Marque pelo menos um campo da etiqueta de produto.";
        if (cfg.reduzida() && cfg.larguraEtiquetaMm() < 10)
            return "Com " + cfg.colunas() + " por linha cada etiqueta ficaria com só "
                    + ImpressoraEtiqueta.fmt(Math.round(cfg.larguraEtiquetaMm() * 10) / 10.0) + " mm.\n"
                    + "Diminua as etiquetas por linha ou o espaço entre elas.";
        if ("SPOOLER".equals(cfg.conexao) && cfg.impressora.isEmpty()) return "Escolha a impressora do Windows.";
        if ("REDE".equals(cfg.conexao) && cfg.ip.isEmpty()) return "Informe o IP da impressora.";
        if (!cfg.grafico() && "MESMA".equals(cfg.conexao) && !termica.ImpressoraTermica.configurada())
            return "A impressora térmica do sistema ainda não foi configurada (Cadastros > Impressora Térmica).\n"
                    + "Configure-a ou escolha outra impressora.";
        return null;
    }

    /** 0 = etiqueta de exemplo; 1 = teste de medida (moldura); 2 = teste de distancia (3 linhas com regua). */
    private void imprimirTeste(int tipo) {
        String erro = validar();
        if (erro != null) { JOptionPane.showMessageDialog(this, erro, "Etiqueta", JOptionPane.WARNING_MESSAGE); return; }
        if (tipo > 0 && !cfg.usaTamanho()) {
            JOptionPane.showMessageDialog(this, "Na térmica de cupom a etiqueta não tem medida fixa (é a bobina).\n"
                    + "Vai sair um teste com a largura da bobina.", "Etiqueta", JOptionPane.INFORMATION_MESSAGE);
        }
        final ConfigEtiqueta copia = cfg.copia();
        final java.util.List<ImpressoraEtiqueta.Dados> lista;
        if (tipo == 1) {
            lista = ImpressoraEtiqueta.testeMedida(copia);
        } else if (tipo == 2) {
            lista = ImpressoraEtiqueta.testeDistancia(copia);
        } else {
            ImpressoraEtiqueta.Dados d = exemplo.texto != null
                    ? ImpressoraEtiqueta.Dados.textoLivre(exemplo.texto, exemplo.barras, copia.colunas())
                    : new ImpressoraEtiqueta.Dados(exemplo.descricao, exemplo.codigo, exemplo.controle, exemplo.localizacao, copia.colunas());
            lista = Collections.singletonList(d);
        }
        executar(() -> ImpressoraEtiqueta.imprimir(copia, lista), null);
    }

    private void calibrar() {
        String erro = validar();
        if (erro != null) { JOptionPane.showMessageDialog(this, erro, "Etiqueta", JOptionPane.WARNING_MESSAGE); return; }
        if (cfg.grafico()) {
            JOptionPane.showMessageDialog(this, "Pelo driver do Windows a calibração é feita na própria impressora:\n\n"
                    + "• No Windows: Painel de Controle > Dispositivos e Impressoras > botão direito na impressora >\n"
                    + "   Preferências de impressão (ou o utilitário do fabricante) > Calibrar / Calibração do sensor.\n"
                    + "• Na maioria das impressoras de etiqueta também dá para calibrar segurando o botão FEED\n"
                    + "   (ou PAUSE + FEED) até piscar e soltar: ela puxa algumas etiquetas e mede sozinha.\n\n"
                    + "Depois imprima o Teste de distância para conferir.", "Calibrar sensor", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(this, "A impressora vai puxar algumas etiquetas em branco para medir o tamanho\n"
                + "e a distância entre elas (sensor: " + cbSensor.getSelectedItem() + ").\n\nContinuar?", "Calibrar sensor",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        final ConfigEtiqueta copia = cfg.copia();
        executar(() -> { ImpressoraEtiqueta.calibrarZpl(copia); return 0; },
                "Calibração enviada. Quando a impressora parar, imprima o Teste de distância para conferir.");
    }

    private interface Acao { Object rodar() throws Exception; }

    private void executar(Acao acao, String sucesso) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                acao.rodar();
                return null;
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    get();
                    if (sucesso != null) JOptionPane.showMessageDialog(PainelConfigEtiqueta.this, sucesso, "Etiqueta",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(PainelConfigEtiqueta.this, "Não foi possível imprimir:\n" + t.getMessage(),
                            "Etiqueta", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Valida e grava em config/etiqueta.properties. true = salvou. */
    public boolean salvar() {
        String erro = validar();
        if (erro != null) { JOptionPane.showMessageDialog(this, erro, "Etiqueta", JOptionPane.WARNING_MESSAGE); return false; }
        if (cfg.reduzida() && JOptionPane.showConfirmDialog(this, cfg.avisoReducao() + "\n\nSalvar assim?", "Etiquetas por linha",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return false;
        try {
            cfg.salvar();
            if (aoSalvar != null) aoSalvar.run();
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar:\n" + e.getMessage(), "Etiqueta",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    public ConfigEtiqueta configuracao() { return cfg; }
}
