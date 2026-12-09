package visao;

import util.Conexao;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 1.31.1: ENTREGAR (tela "Emitir Documento"): endereco de entrega, data de entrega, data de retirada e observacoes
 * do pedido, gravados na tabela venda_entrega, e a Ordem de Entrega na TERMICA (80mm) ou em A4 (PDF).
 * O que fica gravado volta nas proximas impressoes (Pedido A4 / Ordem de Entrega do sistema e do App de Vendas).
 */
public final class EntregaPedido {

    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");
    private static final NumberFormat QTD = NumberFormat.getNumberInstance(new Locale("pt", "BR"));
    private static volatile boolean tabelaOk;

    static { QTD.setMaximumFractionDigits(3); }

    private EntregaPedido() { }

    /** Dados gravados da entrega do pedido. */
    public static final class Entrega {
        public String endereco = "", observacoes = "";
        public Date dataEntrega, dataRetirada;
    }

    // =====================================================================
    // BANCO
    // =====================================================================
    static void garantirTabela(Connection c) throws SQLException {
        if (tabelaOk) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS venda_entrega ("
                    + " venda_id BIGINT NOT NULL PRIMARY KEY,"
                    + " endereco VARCHAR(400),"
                    + " data_entrega DATE NULL,"
                    + " data_retirada DATE NULL,"
                    + " observacoes VARCHAR(1000),"
                    + " usuario VARCHAR(50),"
                    + " atualizado DATETIME NOT NULL"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        }
        tabelaOk = true;
    }

    /** null = pedido sem entrega gravada. */
    public static Entrega carregar(Connection c, long idVenda) {
        try {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT endereco, data_entrega, data_retirada, observacoes FROM venda_entrega WHERE venda_id = ?")) {
                ps.setLong(1, idVenda);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    Entrega e = new Entrega();
                    e.endereco = nvl(rs.getString(1));
                    e.dataEntrega = rs.getDate(2);
                    e.dataRetirada = rs.getDate(3);
                    e.observacoes = nvl(rs.getString(4));
                    return e;
                }
            }
        } catch (SQLException e) {
            System.err.println("[Entrega] nao carregada: " + e.getMessage());
            return null;
        }
    }

    public static void gravar(long idVenda, Entrega e, String usuario) throws SQLException {
        try (Connection c = Conexao.getConexao()) {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO venda_entrega "
                    + "(venda_id, endereco, data_entrega, data_retirada, observacoes, usuario, atualizado) VALUES (?,?,?,?,?,?,NOW()) "
                    + "ON DUPLICATE KEY UPDATE endereco=VALUES(endereco), data_entrega=VALUES(data_entrega), "
                    + "data_retirada=VALUES(data_retirada), observacoes=VALUES(observacoes), usuario=VALUES(usuario), atualizado=NOW()")) {
                ps.setLong(1, idVenda);
                ps.setString(2, corta(e.endereco, 400));
                ps.setDate(3, e.dataEntrega == null ? null : new java.sql.Date(e.dataEntrega.getTime()));
                ps.setDate(4, e.dataRetirada == null ? null : new java.sql.Date(e.dataRetirada.getTime()));
                ps.setString(5, corta(e.observacoes, 1000));
                ps.setString(6, corta(usuario, 50));
                ps.executeUpdate();
            }
        }
    }

    /** 1.31.1: datas vindas do App de Vendas (aaaa-mm-dd): grava so as datas, mantendo endereco e observacoes. */
    public static void gravarDatas(long idVenda, java.time.LocalDate entrega, java.time.LocalDate retirada, String usuario) throws SQLException {
        try (Connection c = Conexao.getConexao()) {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO venda_entrega "
                    + "(venda_id, data_entrega, data_retirada, usuario, atualizado) VALUES (?,?,?,?,NOW()) "
                    + "ON DUPLICATE KEY UPDATE data_entrega=VALUES(data_entrega), data_retirada=VALUES(data_retirada), "
                    + "usuario=VALUES(usuario), atualizado=NOW()")) {
                ps.setLong(1, idVenda);
                ps.setDate(2, entrega == null ? null : java.sql.Date.valueOf(entrega));
                ps.setDate(3, retirada == null ? null : java.sql.Date.valueOf(retirada));
                ps.setString(4, corta(usuario, 50));
                ps.executeUpdate();
            }
        }
    }

    /** 1.31.3: observacao da Ordem de Entrega vinda do App de Vendas: grava so a observacao. */
    public static void gravarObservacao(long idVenda, String obs, String usuario) throws SQLException {
        try (Connection c = Conexao.getConexao()) {
            garantirTabela(c);
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO venda_entrega "
                    + "(venda_id, observacoes, usuario, atualizado) VALUES (?,?,?,NOW()) "
                    + "ON DUPLICATE KEY UPDATE observacoes=VALUES(observacoes), usuario=VALUES(usuario), atualizado=NOW()")) {
                ps.setLong(1, idVenda);
                ps.setString(2, corta(obs, 1000));
                ps.setString(3, corta(usuario, 50));
                ps.executeUpdate();
            }
        }
    }

    /** Uma entrega ou retirada marcada (para a Agenda de Entregas). */
    public static final class Marca {
        public long pedido;
        public java.time.LocalDate dia;
        public boolean retirada;
        public String cliente = "", endereco = "", observacoes = "", status = "";
        public double valor;
    }

    /** Entregas e retiradas marcadas entre os dias (inclusive), por dia. */
    public static List<Marca> marcas(java.time.LocalDate de, java.time.LocalDate ate) throws SQLException {
        List<Marca> l = new ArrayList<>();
        try (Connection c = Conexao.getConexao()) {
            garantirTabela(c);
            String sql = "SELECT e.venda_id, e.data_entrega, e.data_retirada, e.endereco, e.observacoes, "
                    + "v.nome_cliente, v.id_cliente, v.valor_total, v.status FROM venda_entrega e LEFT JOIN vendas v ON v.id = e.venda_id "
                    + "WHERE (e.data_entrega BETWEEN ? AND ?) OR (e.data_retirada BETWEEN ? AND ?)";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDate(1, java.sql.Date.valueOf(de));
                ps.setDate(2, java.sql.Date.valueOf(ate));
                ps.setDate(3, java.sql.Date.valueOf(de));
                ps.setDate(4, java.sql.Date.valueOf(ate));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        for (int k = 0; k < 2; k++) {
                            java.sql.Date d = rs.getDate(k == 0 ? 2 : 3);
                            if (d == null) continue;
                            java.time.LocalDate dia = d.toLocalDate();
                            if (dia.isBefore(de) || dia.isAfter(ate)) continue;
                            Marca m = new Marca();
                            m.pedido = rs.getLong(1);
                            m.dia = dia;
                            m.retirada = k == 1;
                            m.endereco = nvl(rs.getString(4));
                            m.observacoes = nvl(rs.getString(5));
                            String id = nvl(rs.getString(7));
                            m.cliente = (id.isEmpty() ? "" : id + " - ") + nvl(rs.getString(6));
                            m.valor = rs.getDouble(8);
                            m.status = nvl(rs.getString(9));
                            l.add(m);
                        }
                    }
                }
            }
        }
        l.sort((a, b) -> a.dia.equals(b.dia) ? Long.compare(a.pedido, b.pedido) : a.dia.compareTo(b.dia));
        return l;
    }

    /** Aplica a entrega gravada no Pedido A4 (endereco, datas e observacoes). */
    static void aplicar(PedidoA4.Pedido p, Entrega e) {
        if (e == null) return;
        if (!e.endereco.isEmpty()) p.enderecoEntrega = e.endereco;
        p.dataEntrega = e.dataEntrega;
        p.dataRetirada = e.dataRetirada;
        if (!e.observacoes.isEmpty()) p.observacoes = e.observacoes;
    }

    // =====================================================================
    // TELA
    // =====================================================================
    public static void abrir(Component pai, long idVenda, String usuario) {
        PedidoA4.Pedido p;
        try {
            if (pai != null) pai.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            p = PedidoA4.carregar(idVenda);   // ja vem com a entrega gravada (ou o endereco do cadastro)
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(pai, "Não foi possível carregar o pedido " + idVenda + ":\n" + ex.getMessage(),
                    "Entregar", JOptionPane.ERROR_MESSAGE);
            return;
        } finally {
            if (pai != null) pai.setCursor(Cursor.getDefaultCursor());
        }
        p.emitidoPor = usuario == null ? "" : usuario;

        JTextArea txtEndereco = area(p.enderecoEntrega, 3);
        // data com o calendario (botao ao lado) e o dia da semana
        estoque.CampoData txtEntrega = new estoque.CampoData(), txtRetirada = new estoque.CampoData();
        txtEntrega.setData(local(p.dataEntrega));
        txtRetirada.setData(local(p.dataRetirada));
        JTextArea txtObs = area(p.observacoes, 3);

        JPanel painel = new JPanel(new GridBagLayout());
        painel.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.NORTHWEST;
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2;
        painel.add(new JLabel("<html><b>Pedido Nº " + p.numero + "</b> - " + html(p.cliente.nome) + "<br>"
                + p.itens.size() + " item(ns)</html>"), g);
        g.gridwidth = 1;
        g.gridy++;
        painel.add(new JLabel("Endereço de entrega:"), g);
        g.gridx = 1;
        painel.add(new JScrollPane(txtEndereco), g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Data de entrega:"), g);
        g.gridx = 1;
        painel.add(txtEntrega, g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Data de retirada:"), g);
        g.gridx = 1;
        painel.add(txtRetirada, g);
        g.gridx = 1; g.gridy++;
        JLabel dica = new JLabel("Em branco = linha para preencher à mão. As datas aparecem em Vendas > Agenda de Entregas.");
        dica.setForeground(new Color(100, 112, 128));
        painel.add(dica, g);
        g.gridx = 0; g.gridy++;
        painel.add(new JLabel("Observações:"), g);
        g.gridx = 1;
        painel.add(new JScrollPane(txtObs), g);

        Object[] op = {"Térmica (80mm)", "A4 (PDF)", "Só gravar", "Cancelar"};
        while (true) {
            int r = JOptionPane.showOptionDialog(pai, painel, "Entregar - Ordem de Entrega do pedido " + idVenda,
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (r < 0 || r == 3) return;
            Entrega e = new Entrega();
            e.endereco = txtEndereco.getText().trim().replaceAll("\\s*\\r?\\n\\s*", " ");
            e.observacoes = txtObs.getText().trim();
            try {
                e.dataEntrega = data(txtEntrega, "Data de entrega");
                e.dataRetirada = data(txtRetirada, "Data de retirada");
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(pai, ex.getMessage(), "Entregar", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            try {
                gravar(idVenda, e, usuario);
            } catch (SQLException ex) {
                JOptionPane.showMessageDialog(pai, "Não foi possível gravar a entrega:\n" + ex.getMessage(),
                        "Entregar", JOptionPane.ERROR_MESSAGE);
                return;
            }
            aplicar(p, e);
            if (r == 0) {
                termica.ImpressoraTermica.imprimirLinhas(pai, linhasTermica(p), "Ordem de Entrega " + idVenda);
            } else if (r == 1) {
                try {
                    File arq = PedidoA4.gerarPdf(p, new File(PedidoA4.pastaPdf(), "PEDIDO_A4_" + p.numero + ".pdf"));
                    Desktop.getDesktop().open(arq);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(pai, "Erro ao gerar / abrir o PDF:\n" + ex.getMessage(),
                            "Entregar", JOptionPane.ERROR_MESSAGE);
                }
            } else {
                JOptionPane.showMessageDialog(pai, "Entrega do pedido " + idVenda + " gravada.", "Entregar",
                        JOptionPane.INFORMATION_MESSAGE);
            }
            return;
        }
    }

    // =====================================================================
    // TERMICA (80mm)
    // =====================================================================
    static List<String> linhasTermica(PedidoA4.Pedido p) {
        int col = 48;
        try { col = Integer.parseInt(ConfiguracaoFiscal.get("impressao.colunas", "48")); } catch (Exception ignored) { }
        String traco = repetir('-', col), duplo = repetir('=', col);
        List<String> l = new ArrayList<>();
        ImpressaoPedido.adicionarCabecalhoEmpresa(l, col);
        l.add(duplo);
        l.add(centro("ORDEM DE ENTREGA", col));
        l.add(centro("PEDIDO N. " + p.numero, col));
        l.add(centro("DOCUMENTO SEM VALOR FISCAL", col));
        l.add(duplo);
        l.add("Data do pedido: " + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(p.data));
        quebrar(l, "Cliente: " + (p.cliente.id.isEmpty() ? "" : p.cliente.id + " - ") + p.cliente.nome, col);
        if (!p.cliente.telefone.isEmpty()) quebrar(l, "Fone: " + p.cliente.telefone, col);
        l.add(traco);
        l.add("ENDERECO DE ENTREGA:");
        quebrar(l, p.enderecoEntrega.isEmpty() ? "-" : p.enderecoEntrega, col);
        l.add(traco);
        l.add(duasColunas("DATA DE ENTREGA:", p.dataEntrega == null ? "____/____/______" : DATA.format(p.dataEntrega), col));
        l.add(duasColunas("DATA DE RETIRADA:", p.dataRetirada == null ? "____/____/______" : DATA.format(p.dataRetirada), col));
        l.add(duasColunas("HORARIO:", "____:____", col));
        l.add(traco);
        l.add("QTD   UN  CODIGO / DESCRICAO");
        l.add(traco);
        for (PedidoA4.Item it : p.itens) {
            String cod = it.codigoImpresso.isEmpty() ? it.codigo : it.codigoImpresso;
            String q = QTD.format(it.quantidade);
            List<String> pedacos = new ArrayList<>();
            quebrar(pedacos, String.format("%-5s %-3s %s %s", q, it.unidade, cod, it.descricao), col);
            l.add(pedacos.get(0));
            if (pedacos.size() > 1) {   // continuacao da descricao recuada, embaixo da descricao
                String resto = String.join(" ", pedacos.subList(1, pedacos.size()));
                List<String> rec = new ArrayList<>();
                quebrar(rec, resto, col - 10);
                for (String s : rec) l.add("          " + s);
            }
            if (!it.unidades.isEmpty()) quebrar(l, "      Unidade(s): " + String.join(", ", it.unidades), col);
        }
        l.add(traco);
        l.add(duasColunas("ITENS:", String.valueOf(p.itens.size()), col));
        l.add(duasColunas("FORMA DE PAGAMENTO:", p.formaPagamento.toUpperCase(), col));
        StringBuilder obs = new StringBuilder(p.observacoes == null ? "" : p.observacoes.trim());
        for (PedidoA4.Equipamento eq : p.equipamentos) {
            if (eq.acompanha.isEmpty()) continue;
            if (obs.length() > 0) obs.append("\n");
            obs.append(eq.identificacao).append(" - ").append(eq.acompanha);
        }
        if (obs.length() > 0) {
            l.add(traco);
            l.add("OBSERVACOES:");
            for (String s : obs.toString().split("\\r?\\n")) quebrar(l, s, col);
        }
        l.add(traco);
        l.add("");
        l.add("Entregue por: " + repetir('_', Math.max(10, col - 14)));
        l.add("");
        l.add("Recebido por: " + repetir('_', Math.max(10, col - 14)));
        l.add("");
        l.add("RG/CPF: " + repetir('_', Math.max(6, col - 25)) + " Data: __/__");
        l.add("");
        l.add(centro("Emitido em " + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date())
                + (p.emitidoPor.isEmpty() ? "" : " por " + p.emitidoPor), col));
        l.add("");
        l.add("");
        return l;
    }

    // =====================================================================
    // AUXILIARES
    // =====================================================================
    private static Date data(estoque.CampoData campoData, String campo) {
        java.time.LocalDate d;
        try {
            d = campoData.getData();
        } catch (Exception e) {
            throw new IllegalArgumentException(campo + " inválida. Use dd/mm/aaaa ou escolha no calendário.");
        }
        return d == null ? null : java.sql.Date.valueOf(d);
    }

    public static java.time.LocalDate local(Date d) {
        if (d == null) return null;
        if (d instanceof java.sql.Date) return ((java.sql.Date) d).toLocalDate();
        return d.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate();
    }

    private static JTextArea area(String texto, int linhas) {
        JTextArea a = new JTextArea(texto == null ? "" : texto, linhas, 42);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        return a;
    }

    private static void quebrar(List<String> l, String s, int col) {
        s = s == null ? "" : s.trim();
        while (s.length() > col) {
            int corte = s.lastIndexOf(' ', col);
            if (corte <= 0) corte = col;
            l.add(s.substring(0, corte));
            s = s.substring(corte).trim();
        }
        l.add(s);
    }

    private static String repetir(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String centro(String s, int col) {
        if (s.length() >= col) return s.substring(0, col);
        return repetir(' ', (col - s.length()) / 2) + s;
    }

    private static String duasColunas(String esq, String dir, int col) {
        int espaco = col - esq.length() - dir.length();
        if (espaco < 1) return esq + " " + dir;
        return esq + repetir(' ', espaco) + dir;
    }

    private static String corta(String s, int max) { return s == null ? null : s.length() > max ? s.substring(0, max) : s; }

    private static String nvl(String s) { return s == null ? "" : s.trim(); }

    private static String html(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
