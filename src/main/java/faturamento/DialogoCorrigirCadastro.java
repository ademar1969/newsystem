package faturamento;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Correcao rapida do cadastro direto da tela de erros:
 *  - CLIENTE: nome, CPF/CNPJ, IE, endereco, bairro, cidade, UF, CEP, e-mail, telefone (tabela cadastro)
 *  - PRODUTO: descricao, unidade, NCM, CFOP, preco (tabela produtos)
 * So aparecem os campos que existem na tabela. Grava apenas o que foi alterado.
 */
class DialogoCorrigirCadastro extends JDialog {

    private final FaturamentoRepository repo = new FaturamentoRepository();
    private final boolean cliente;
    private final int id;
    private final Map<String, JTextField> campos = new LinkedHashMap<>();
    private final Map<String, String> originais = new LinkedHashMap<>();
    private boolean salvou = false;
    private final Runnable abrirTelaCompleta;

    private DialogoCorrigirCadastro(Window pai, boolean cliente, int id, String destaque, Runnable abrirTelaCompleta) throws Exception {
        super(pai, cliente ? "Corrigir cadastro do cliente " + id : "Corrigir cadastro do produto " + id, ModalityType.APPLICATION_MODAL);
        this.cliente = cliente;
        this.id = id;
        this.abrirTelaCompleta = abrirTelaCompleta;

        Map<String, String> dados = cliente ? repo.lerCadastroCliente(id) : repo.lerProduto(id);
        if (dados.isEmpty()) throw new Exception((cliente ? "Cliente " : "Produto ") + id + " não encontrado.");
        Set<String> existentes = dados.keySet();

        String[][] def = cliente ? new String[][]{
                {"nome", "Nome / Razão social"}, {"cpf_cnpj", "CPF / CNPJ"}, {"rg_ie", "Inscrição Estadual (ou ISENTO)"},
                {"ie", "Inscrição Estadual"}, {"inscricao_estadual", "Inscrição Estadual"},
                {"endereco", "Endereço (rua e número)"}, {"numero", "Número"}, {"complemento", "Complemento"},
                {"bairro", "Bairro"}, {"cidade", "Cidade"}, {"estado", "UF"}, {"cep", "CEP"},
                {"cod_municipio", "Código IBGE da cidade (7 números)"},
                {"email", "E-mail"}, {"telefone", "Telefone"}}
                : new String[][]{
                {"descricao", "Descrição"}, {"unidade", "Unidade (UN, PC, KG, M...)"}, {"ncm", "NCM (8 números)"},
                {"cest", "CEST"}, {"cfop", "CFOP do produto"}, {"preco", "Preço de venda"}};

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        int linha = 0;
        boolean temIe = false;
        for (String[] d : def) {
            String col = d[0];
            if (!existentes.contains(col)) continue;
            if (cliente && (col.equals("ie") || col.equals("inscricao_estadual")) && temIe) continue;
            if (cliente && (col.equals("rg_ie") || col.equals("ie") || col.equals("inscricao_estadual"))) temIe = true;
            JTextField tf = new JTextField(dados.get(col), col.equals("nome") || col.equals("descricao") || col.equals("endereco") ? 40 : 22);
            campos.put(col, tf);
            originais.put(col, dados.get(col));
            g.gridx = 0; g.gridy = linha; g.weightx = 0; g.fill = GridBagConstraints.NONE;
            form.add(UiFat.rotulo(d[1] + ":"), g);
            g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
            if (!cliente && col.equals("ncm")) form.add(campoNcmComBusca(tf), g);
            else if (cliente && col.equals("cep")) form.add(campoCepComBusca(tf), g);
            else form.add(tf, g);
            linha++;
        }

        JPanel raiz = new JPanel(new BorderLayout(8, 8));
        raiz.setBorder(new EmptyBorder(12, 12, 12, 12));
        JLabel info = new JLabel("<html><b>Problema:</b> " + PreviaNotaHtml.esc(destaque == null ? "" : destaque)
                + (cliente ? "<br><i>Com CPF, o campo de IE guarda o RG (não vai para a nota). Com CNPJ informe a IE ou ISENTO.</i>" : "")
                + "</html>");
        info.setForeground(UiFat.VERMELHO);
        raiz.add(info, BorderLayout.NORTH);
        raiz.add(new JScrollPane(form), BorderLayout.CENTER);

        JPanel rodape = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        if (abrirTelaCompleta != null) {
            JButton completo = UiFat.botaoLeve(cliente ? "Abrir tela de Clientes..." : "Abrir tela de Produtos...");
            completo.addActionListener(e -> { dispose(); abrirTelaCompleta.run(); });
            rodape.add(completo);
        }
        JButton salvar = UiFat.botao("Salvar", UiFat.VERDE);
        JButton cancelar = UiFat.botaoLeve("Cancelar");
        rodape.add(salvar);
        rodape.add(cancelar);
        raiz.add(rodape, BorderLayout.SOUTH);

        salvar.addActionListener(e -> salvar());
        cancelar.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(salvar);

        setContentPane(raiz);
        pack();
        setSize(Math.max(getWidth(), 620), Math.min(getHeight() + 20, 640));
        setLocationRelativeTo(pai);
    }

    /** Campo CEP + botao que busca o endereco e o codigo IBGE na internet (ViaCEP). */
    private JPanel campoCepComBusca(JTextField tfCep) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setOpaque(false);
        p.add(tfCep, BorderLayout.CENTER);
        JButton buscar = UiFat.botao("Buscar pelo CEP", UiFat.AZUL);
        buscar.setBorder(new EmptyBorder(5, 10, 5, 10));
        buscar.setToolTipText("Preenche cidade, UF e código IBGE pelo CEP (e rua/bairro se estiverem vazios)");
        buscar.addActionListener(e -> {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            String cep = tfCep.getText();
            new SwingWorker<consulta.CepService.Endereco, Void>() {
                @Override protected consulta.CepService.Endereco doInBackground() throws Exception {
                    return consulta.CepService.consultar(cep);
                }
                @Override protected void done() {
                    setCursor(Cursor.getDefaultCursor());
                    try {
                        consulta.CepService.Endereco end = get();
                        tfCep.setText(end.cep);
                        preencher("cidade", end.cidade.toUpperCase(), true);
                        preencher("estado", end.uf, true);
                        preencher("cod_municipio", end.ibge, !end.ibge.isEmpty());
                        preencher("bairro", end.bairro.toUpperCase(), false);
                        preencher("endereco", end.logradouro, false);
                        if (end.ibge.isEmpty()) {
                            JOptionPane.showMessageDialog(DialogoCorrigirCadastro.this,
                                    "O CEP foi achado, mas sem o código IBGE. Digite o código no campo.", "CEP", JOptionPane.WARNING_MESSAGE);
                        }
                    } catch (Exception ex) {
                        Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                        JOptionPane.showMessageDialog(DialogoCorrigirCadastro.this, c.getMessage()
                                + "\n\nSem internet: digite o código IBGE da cidade no campo (consulte em ibge.gov.br).",
                                "CEP", JOptionPane.WARNING_MESSAGE);
                    }
                }
            }.execute();
        });
        p.add(buscar, BorderLayout.EAST);
        return p;
    }

    /** Preenche um campo do formulario (se existir); sobrescrever=false so preenche se estiver vazio. */
    private void preencher(String col, String valor, boolean sobrescrever) {
        JTextField tf = campos.get(col);
        if (tf == null || valor == null || valor.trim().isEmpty()) return;
        if (!sobrescrever && !tf.getText().trim().isEmpty()) return;
        if (!valor.equals(tf.getText())) {
            tf.setText(valor);
            tf.setBackground(new Color(222, 245, 230));
        }
    }

    /** Campo NCM + botao que pesquisa o NCM na web e preenche o campo com o escolhido. */
    private JPanel campoNcmComBusca(JTextField tfNcm) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setOpaque(false);
        p.add(tfNcm, BorderLayout.CENTER);
        JButton buscar = UiFat.botao("Buscar NCM na web...", UiFat.AZUL);
        buscar.setBorder(new EmptyBorder(5, 10, 5, 10));
        buscar.setToolTipText("Pesquisa o NCM na tabela oficial (Receita/Siscomex) pela descrição do produto");
        buscar.addActionListener(e -> {
            JTextField tfDesc = campos.get("descricao");
            String desc = tfDesc != null ? tfDesc.getText() : originais.getOrDefault("descricao", "");
            String ncm = DialogoBuscaNcm.escolher(buscar, desc, tfNcm.getText());
            if (ncm != null) {
                tfNcm.setText(ncm);
                tfNcm.setBackground(new Color(222, 245, 230)); // destaca o campo alterado
                if (getRootPane().getDefaultButton() != null) getRootPane().getDefaultButton().requestFocusInWindow();
            }
        });
        p.add(buscar, BorderLayout.EAST);
        return p;
    }

    private void salvar() {
        Map<String, String> alterados = new LinkedHashMap<>();
        for (Map.Entry<String, JTextField> e : campos.entrySet()) {
            String novo = e.getValue().getText().trim();
            String col = e.getKey();
            if (col.equals("ncm") || col.equals("cep") || col.equals("cfop") || col.equals("cest") || col.equals("cod_municipio")) novo = novo.replaceAll("[^0-9]", "");
            if (col.equals("cod_municipio") && !novo.isEmpty() && !novo.matches("\\d{7}")) {
                JOptionPane.showMessageDialog(this, "O código IBGE precisa ter 7 números (ex.: Valinhos/SP = 3556206).", "Código IBGE", JOptionPane.WARNING_MESSAGE);
                e.getValue().requestFocusInWindow();
                return;
            }
            if (col.equals("estado") || col.equals("unidade")) novo = novo.toUpperCase();
            if (col.equals("ncm") && !novo.isEmpty() && !novo.matches("\\d{8}")) {
                JOptionPane.showMessageDialog(this, "O NCM precisa ter 8 números.", "NCM", JOptionPane.WARNING_MESSAGE);
                e.getValue().requestFocusInWindow();
                return;
            }
            if (col.equals("cpf_cnpj")) {
                String n = novo.replaceAll("[^0-9]", "");
                if (!n.isEmpty() && !(n.length() == 11 ? ValidadorFaturamento.cpfValido(n) : n.length() == 14 && ValidadorFaturamento.cnpjValido(n))) {
                    int op = JOptionPane.showConfirmDialog(this, "CPF/CNPJ parece inválido (" + novo + "). Salvar assim mesmo?",
                            "CPF/CNPJ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                    if (op != JOptionPane.YES_OPTION) return;
                }
            }
            if (!novo.equals(originais.get(col) == null ? "" : originais.get(col).trim())) alterados.put(col, novo);
        }
        if (alterados.isEmpty()) { dispose(); return; }
        try {
            if (cliente) repo.atualizarCadastroCliente(id, alterados);
            else repo.atualizarProduto(id, alterados);
            salvou = true;
            dispose();
        } catch (Exception ex) {
            UiFat.erro(this, "Salvar cadastro", ex);
        }
    }

    /** Abre a correcao. Retorna true se algo foi gravado. */
    static boolean corrigir(Component pai, Pendencia p, Runnable abrirTelaClientes, Runnable abrirTelaProdutos) {
        boolean cli = p.tipo == Pendencia.Tipo.CLIENTE;
        try {
            DialogoCorrigirCadastro d = new DialogoCorrigirCadastro(SwingUtilities.getWindowAncestor(pai), cli, p.idReferencia,
                    p.mensagem, cli ? abrirTelaClientes : abrirTelaProdutos);
            d.setVisible(true);
            return d.salvou;
        } catch (Exception e) {
            UiFat.erro(pai, "Corrigir cadastro", e);
            return false;
        }
    }
}
