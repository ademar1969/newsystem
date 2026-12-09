package cadastro;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1.9.8: exclusão de CLIENTE e FORNECEDOR.
 * Regra: só exclui quem não tem NENHUM registro no sistema (vendas, notas, crediário, entradas...).
 * O registro excluído não some: vai para a tabela "<tabela>_excluido" (com data e usuário) e pode ser
 * consultado e restaurado em "Clientes excluídos" / "Fornecedores excluídos".
 */
public final class ExclusaoCadastro {

    private ExclusaoCadastro() { }

    /** Onde o cadastro pode estar sendo usado: tabela, coluna e tipo de comparação. */
    public static final class Ref {
        final String tabela, coluna, tipo, descricao;   // tipo: ID, DOC ou NOME
        Ref(String tabela, String coluna, String tipo, String descricao) {
            this.tabela = tabela; this.coluna = coluna; this.tipo = tipo; this.descricao = descricao;
        }
    }

    public static final List<Ref> REFS_CLIENTE = new ArrayList<>();
    public static final List<Ref> REFS_FORNECEDOR = new ArrayList<>();
    /** 1.9.12: onde o PRODUTO aparece pelo controle (produtos.controle). Qualquer registro = não pode excluir, só inativar. */
    public static final List<Ref> REFS_PRODUTO = new ArrayList<>();
    /** 1.9.12: onde o PRODUTO aparece pelo código (produtos.codigo_produto) - tabelas que gravam o código e não o controle. */
    public static final List<Ref> REFS_PRODUTO_CODIGO = new ArrayList<>();
    static {
        REFS_PRODUTO.add(new Ref("pre_vendas", "COD_PRODUTO", "ID", "vendas / pré-vendas (cupom e nota)"));
        REFS_PRODUTO.add(new Ref("itens_venda", "codigo_produto", "ID", "pedidos de venda (cupom e nota)"));
        REFS_PRODUTO.add(new Ref("pedidos_itens", "COD_PRODUTO", "ID", "pedidos"));
        REFS_PRODUTO.add(new Ref("orcamento_item", "controle", "ID", "orçamentos"));
        REFS_PRODUTO.add(new Ref("notas_entrada_itens", "ID_PRODUTO", "ID", "compras (notas de entrada)"));
        REFS_PRODUTO.add(new Ref("produto_fornecedor", "ID_PRODUTO", "ID", "compras (produto x fornecedor)"));
        REFS_PRODUTO.add(new Ref("devolucao_compra_item", "ID_PRODUTO", "ID", "devoluções de compra"));
        REFS_PRODUTO.add(new Ref("devolucao_item", "controle", "ID", "devoluções / trocas"));
        REFS_PRODUTO.add(new Ref("estoque_movimento", "controle", "ID", "movimento de estoque"));
        REFS_PRODUTO.add(new Ref("equipamento_unidade", "controle", "ID", "equipamentos (unidades)"));
        REFS_PRODUTO.add(new Ref("equipamento_movimento", "controle", "ID", "movimento de equipamentos"));
        REFS_PRODUTO.add(new Ref("equipamento_venda_item", "controle", "ID", "equipamentos vendidos / comodato"));
        REFS_PRODUTO.add(new Ref("equipamento_pedido_item", "controle", "ID", "pedidos à fábrica"));
        REFS_PRODUTO_CODIGO.add(new Ref("itens_venda", "codigo_produto", "ID", "pedidos de venda (cupom e nota)"));
        REFS_PRODUTO_CODIGO.add(new Ref("orcamento_item", "codigo_produto", "ID", "orçamentos"));
        REFS_PRODUTO_CODIGO.add(new Ref("devolucao_item", "codigo_produto", "ID", "devoluções / trocas"));
        REFS_PRODUTO_CODIGO.add(new Ref("estoque_movimento", "codigo_produto", "ID", "movimento de estoque"));

        REFS_CLIENTE.add(new Ref("vendas", "cliente_id", "ID", "vendas"));
        REFS_CLIENTE.add(new Ref("vendas", "id_cliente", "ID", "vendas"));
        REFS_CLIENTE.add(new Ref("pre_vendas", "COD_CLIENTE", "ID", "pré-vendas"));
        REFS_CLIENTE.add(new Ref("pedidos_finalizados", "COD_CLIENTE", "ID", "pedidos finalizados"));
        REFS_CLIENTE.add(new Ref("crediario_movimento", "id_cliente", "ID", "crediário"));
        REFS_CLIENTE.add(new Ref("crediario_movimentos", "cliente_id", "ID", "crediário"));
        REFS_CLIENTE.add(new Ref("credito_troca", "id_cliente", "ID", "crédito de troca"));
        REFS_CLIENTE.add(new Ref("devolucao", "id_cliente", "ID", "devoluções"));
        REFS_CLIENTE.add(new Ref("fat_nota", "ID_CLIENTE", "ID", "faturamento / notas"));
        REFS_CLIENTE.add(new Ref("pedido_cancelamento", "id_cliente", "ID", "cancelamentos"));
        REFS_CLIENTE.add(new Ref("pix_cobranca", "id_cliente", "ID", "cobranças PIX"));
        REFS_CLIENTE.add(new Ref("app_venda", "COD_CLIENTE", "ID", "vendas do celular"));
        REFS_CLIENTE.add(new Ref("orcamento", "cliente_id", "ID", "orçamentos"));
        REFS_CLIENTE.add(new Ref("equipamento_unidade", "cliente_id", "ID", "equipamentos com o cliente"));
        REFS_CLIENTE.add(new Ref("equipamento_movimento", "cliente_id", "ID", "movimento de equipamentos"));
        REFS_CLIENTE.add(new Ref("nfce_notas", "CPF_CNPJ_DEST", "DOC", "NFC-e emitidas"));
        REFS_CLIENTE.add(new Ref("fat_nota", "CPF_CNPJ", "DOC", "faturamento / notas"));

        REFS_FORNECEDOR.add(new Ref("notas_entrada", "CNPJ_FORNECEDOR", "DOC", "notas de entrada"));
        REFS_FORNECEDOR.add(new Ref("produto_fornecedor", "CNPJ_FORNECEDOR", "DOC", "produtos x fornecedor"));
        REFS_FORNECEDOR.add(new Ref("devolucao_compra", "CNPJ_FORNECEDOR", "DOC", "devoluções de compra"));
        REFS_FORNECEDOR.add(new Ref("sefaz_dfe", "cnpj_emitente", "DOC", "notas recebidas da SEFAZ"));
        REFS_FORNECEDOR.add(new Ref("produtos", "fornecedor", "NOME", "produtos"));
        REFS_FORNECEDOR.add(new Ref("equipamento_pedido", "fornecedor", "NOME", "pedidos à fábrica"));
        REFS_FORNECEDOR.add(new Ref("equipamento_unidade", "fornecedor_nome", "NOME", "equipamentos na fábrica"));
        REFS_FORNECEDOR.add(new Ref("equipamento_unidade", "proprietario", "NOME", "equipamentos emprestados"));
    }

    private static boolean existe(Connection c, String tabela, String coluna) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, tabela);
            ps.setString(2, coluna);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    private static String digitos(String s) { return s == null ? "" : s.replaceAll("\\D", ""); }

    /**
     * Onde o cadastro está sendo usado ("vendas: 3"...). Lista vazia = pode excluir.
     * @param id    código do cliente (null para fornecedor)
     * @param doc   CPF/CNPJ (com ou sem pontuação)
     * @param nomes nomes para comparar nas referências por nome (razão, fantasia)
     */
    public static List<String> usos(Connection c, List<Ref> refs, String id, String doc, String... nomes) throws SQLException {
        Set<String> l = new LinkedHashSet<>();
        String dig = digitos(doc);
        for (Ref r : refs) {
            if (!existe(c, r.tabela, r.coluna)) continue;
            List<Object> par = new ArrayList<>();
            String cond;
            switch (r.tipo) {
                case "ID":
                    if (id == null || id.trim().isEmpty()) continue;
                    cond = "TRIM(CAST(`" + r.coluna + "` AS CHAR)) = ?";
                    par.add(id.trim());
                    break;
                case "DOC":
                    if (dig.length() < 11) continue;
                    cond = "REPLACE(REPLACE(REPLACE(REPLACE(`" + r.coluna + "`,'.',''),'-',''),'/',''),' ','') = ?";
                    par.add(dig);
                    break;
                default: {
                    List<String> ns = new ArrayList<>();
                    for (String n : nomes) if (n != null && !n.trim().isEmpty()) ns.add(n.trim());
                    if (ns.isEmpty()) continue;
                    StringBuilder sb = new StringBuilder();
                    for (String n : ns) { sb.append(sb.length() > 0 ? " OR " : "").append("UPPER(TRIM(`").append(r.coluna).append("`)) = UPPER(?)"); par.add(n); }
                    cond = "(" + sb + ")";
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM `" + r.tabela + "` WHERE " + cond)) {
                for (int i = 0; i < par.size(); i++) ps.setObject(i + 1, par.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) l.add(r.descricao + ": " + rs.getInt(1));
                }
            }
        }
        return new ArrayList<>(l);
    }

    /**
     * 1.9.12: onde o produto esta sendo usado (pelo controle e pelo codigo). Lista vazia = pode excluir.
     * O mesmo uso achado pelo controle e pelo codigo conta uma vez so (fica o maior numero).
     */
    public static List<String> usosProduto(Connection c, int controle, String codigoProduto) throws SQLException {
        java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
        List<String> a = new ArrayList<>(usos(c, REFS_PRODUTO, String.valueOf(controle), null));
        String cod = codigoProduto == null ? "" : codigoProduto.trim();
        if (!cod.isEmpty() && !"0".equals(cod) && !cod.equals(String.valueOf(controle))) a.addAll(usos(c, REFS_PRODUTO_CODIGO, cod, null));
        for (String s : a) {
            int i = s.lastIndexOf(": ");
            String k = i > 0 ? s.substring(0, i) : s;
            int n = 0;
            try { n = Integer.parseInt(s.substring(i + 2).trim()); } catch (Exception ignored) { }
            m.merge(k, n, Math::max);
        }
        List<String> l = new ArrayList<>();
        for (java.util.Map.Entry<String, Integer> e : m.entrySet()) l.add(e.getKey() + ": " + e.getValue());
        return l;
    }

    /** Cria "<tabela>_excluido" (mesmas colunas + excluido_em e excluido_por). */
    private static String garantirArquivo(Connection c, String tabela) throws SQLException {
        String arq = tabela + "_excluido";
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS `" + arq + "` LIKE `" + tabela + "`");
        }
        if (!existe(c, arq, "excluido_em")) try (Statement st = c.createStatement()) {
            st.execute("ALTER TABLE `" + arq + "` ADD COLUMN excluido_em DATETIME NULL, ADD COLUMN excluido_por VARCHAR(40) NULL");
        }
        // colunas novas da tabela principal entram no arquivo também
        for (String col : colunas(c, tabela)) {
            if (!existe(c, arq, col)) {
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT COLUMN_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                             + "AND TABLE_NAME = '" + tabela + "' AND COLUMN_NAME = '" + col + "'")) {
                    if (rs.next()) try (Statement s2 = c.createStatement()) {
                        s2.execute("ALTER TABLE `" + arq + "` ADD COLUMN `" + col + "` " + rs.getString(1) + " NULL");
                    }
                }
            }
        }
        return arq;
    }

    private static List<String> colunas(Connection c, String tabela) throws SQLException {
        List<String> l = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION")) {
            ps.setString(1, tabela);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) l.add(rs.getString(1)); }
        }
        return l;
    }

    private static String lista(List<String> cols) {
        StringBuilder sb = new StringBuilder();
        for (String s : cols) sb.append(sb.length() > 0 ? ", " : "").append('`').append(s).append('`');
        return sb.toString();
    }

    /** Copia o registro para "<tabela>_excluido" e apaga da tabela (uma transação). */
    public static void excluir(Connection c, String tabela, String colChave, Object valor, String usuario) throws SQLException {
        String arq = garantirArquivo(c, tabela);
        List<String> cols = colunas(c, tabela);
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO `" + arq + "` (" + lista(cols) + ", excluido_em, excluido_por) SELECT "
                    + lista(cols) + ", NOW(), ? FROM `" + tabela + "` WHERE `" + colChave + "` = ?")) {
                ps.setString(1, usuario == null ? "" : usuario);
                ps.setObject(2, valor);
                if (ps.executeUpdate() == 0) throw new SQLException("Registro não encontrado.");
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM `" + tabela + "` WHERE `" + colChave + "` = ?")) {
                ps.setObject(1, valor);
                ps.executeUpdate();
            }
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
    }

    /** Devolve o registro do arquivo para a tabela (se a chave já existir na tabela, avisa). */
    public static void restaurar(Connection c, String tabela, String colChave, Object valor) throws SQLException {
        String arq = garantirArquivo(c, tabela);
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM `" + tabela + "` WHERE `" + colChave + "` = ?")) {
            ps.setObject(1, valor);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) throw new SQLException("Já existe um cadastro ativo com este código/documento.");
            }
        }
        List<String> cols = colunas(c, tabela);
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO `" + tabela + "` (" + lista(cols) + ") SELECT " + lista(cols)
                    + " FROM `" + arq + "` WHERE `" + colChave + "` = ? ORDER BY excluido_em DESC LIMIT 1")) {
                ps.setObject(1, valor);
                if (ps.executeUpdate() == 0) throw new SQLException("Registro não encontrado nos excluídos.");
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM `" + arq + "` WHERE `" + colChave + "` = ?")) {
                ps.setObject(1, valor);
                ps.executeUpdate();
            }
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
    }

    /**
     * Tela de consulta dos excluídos (pesquisa + Restaurar).
     * @param mostrar colunas da tabela a mostrar (a 1ª deve ser a chave)
     * @param titulos títulos das colunas
     */
    public static void abrirExcluidos(Component pai, String titulo, String tabela, String[] mostrar, String[] titulos, Runnable aoRestaurar) {
        Window w = pai == null ? null : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(w, titulo, Dialog.ModalityType.APPLICATION_MODAL);
        String[] cab = new String[titulos.length + 2];
        System.arraycopy(titulos, 0, cab, 0, titulos.length);
        cab[titulos.length] = "Excluído em";
        cab[titulos.length + 1] = "Por";
        DefaultTableModel m = EstiloCadastro.modelo(cab);
        JTable t = EstiloCadastro.tabela(m);
        t.setAutoCreateRowSorter(true);
        JTextField busca = new JTextField(30);
        JLabel info = new JLabel(" ");
        info.setFont(EstiloCadastro.FONTE);

        Runnable carregar = () -> {
            m.setRowCount(0);
            try (Connection c = util.Conexao.getConexao()) {
                String arq = garantirArquivo(c, tabela);
                String termo = busca.getText().trim();
                StringBuilder sql = new StringBuilder("SELECT ");
                for (String s : mostrar) sql.append('`').append(s).append("`, ");
                sql.append("DATE_FORMAT(excluido_em, '%d/%m/%Y %H:%i'), excluido_por FROM `").append(arq).append('`');
                if (!termo.isEmpty()) {
                    sql.append(" WHERE ");
                    for (int i = 0; i < mostrar.length; i++) sql.append(i > 0 ? " OR " : "").append("CAST(`").append(mostrar[i]).append("` AS CHAR) LIKE ?");
                }
                sql.append(" ORDER BY excluido_em DESC LIMIT 1000");
                try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                    if (!termo.isEmpty()) for (int i = 0; i < mostrar.length; i++) ps.setString(i + 1, "%" + termo + "%");
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Object[] row = new Object[cab.length];
                            for (int i = 0; i < cab.length; i++) row[i] = rs.getObject(i + 1);
                            m.addRow(row);
                        }
                    }
                }
                info.setText(m.getRowCount() + " registro(s) excluído(s)");
            } catch (Exception ex) {
                info.setText("Erro: " + ex.getMessage());
            }
        };

        JButton bRestaurar = EstiloCadastro.botaoPrincipal("Restaurar selecionado", () -> {
            int r = t.getSelectedRow();
            if (r < 0) { JOptionPane.showMessageDialog(d, "Selecione um registro na lista."); return; }
            Object chave = m.getValueAt(t.convertRowIndexToModel(r), 0);
            if (JOptionPane.showConfirmDialog(d, "Restaurar " + chave + " - " + m.getValueAt(t.convertRowIndexToModel(r), 1) + "?\n"
                    + "Ele volta para o cadastro.", "Restaurar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            try (Connection c = util.Conexao.getConexao()) {
                restaurar(c, tabela, mostrar[0], chave);
                carregar.run();
                if (aoRestaurar != null) aoRestaurar.run();
                JOptionPane.showMessageDialog(d, "Restaurado.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Não foi possível restaurar:\n" + ex.getMessage(), "Restaurar", JOptionPane.ERROR_MESSAGE);
            }
        });
        JPanel topo = EstiloCadastro.linhaBusca(busca, "código, nome ou documento", carregar, info);
        topo.setBorder(BorderFactory.createEmptyBorder(8, 10, 6, 10));
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        sul.add(bRestaurar);
        sul.add(EstiloCadastro.botaoBarra("Fechar", d::dispose));
        d.setLayout(new BorderLayout());
        d.add(topo, BorderLayout.NORTH);
        d.add(new JScrollPane(t), BorderLayout.CENTER);
        d.add(sul, BorderLayout.SOUTH);
        d.setSize(980, 560);
        d.setLocationRelativeTo(pai);
        carregar.run();
        d.setVisible(true);
    }
}
