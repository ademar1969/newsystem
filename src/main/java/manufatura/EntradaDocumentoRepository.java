package manufatura;

import manufatura.ManufaturaRepository.Insumo;
import manufatura.compra.DocumentoCompra;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.34.0 - Entrada de insumos por documento de compra, como no VendasNFe: XML da NF-e / NFC-e, PDF do DANFE ou do
 * cupom, ou chave de acesso digitada (itens digitados). Cada item vira ENTRADA no insumo escolhido (custo médio e
 * último preço). O sistema lembra o insumo de cada item do fornecedor (CNPJ + código, ou EAN) para a próxima vez e
 * não deixa lançar a mesma chave duas vezes.
 */
public class EntradaDocumentoRepository {

    /** Item do documento e o que fazer com ele. */
    public static class Lancamento {
        public DocumentoCompra.Item item;
        public boolean lancar = true;
        public int insumoId;
        public double fator = 1;   // quanto do insumo vem em 1 unidade do item (saco 25 KG = 25)

        public double quantidadeInsumo() { return ManufaturaRepository.arred3(item.quantidade.doubleValue() * fator); }

        public double custoInsumo() {
            double q = quantidadeInsumo();
            return q > 0 ? ManufaturaRepository.round(item.valorTotal.doubleValue() / q, 4) : 0;
        }
    }

    static void garantir(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS fab_insumo_vinculo ("
                    + " cnpj VARCHAR(14) NOT NULL, codigo VARCHAR(60) NOT NULL, insumo_id INT NOT NULL,"
                    + " fator DECIMAL(15,4) NOT NULL DEFAULT 1, PRIMARY KEY (cnpj, codigo))");
            st.execute("CREATE TABLE IF NOT EXISTS fab_documento_compra ("
                    + " id INT AUTO_INCREMENT PRIMARY KEY, chave VARCHAR(44) NULL, modelo VARCHAR(4) NULL, numero INT NULL,"
                    + " serie INT NULL, emissao DATETIME NULL, cnpj VARCHAR(14) NULL, fornecedor VARCHAR(120) NULL,"
                    + " valor DECIMAL(15,2) NULL, origem VARCHAR(10) NULL, arquivo VARCHAR(200) NULL, itens INT NOT NULL DEFAULT 0,"
                    + " usuario VARCHAR(60) NULL, data_hora DATETIME NOT NULL, UNIQUE KEY uk_fab_doc_chave (chave))");
        }
    }

    private Connection conexao() throws SQLException { return new ManufaturaRepository().conexao(); }

    /** Monta os lançamentos já com o insumo lembrado (vínculo do fornecedor, depois EAN). */
    public List<Lancamento> sugerir(DocumentoCompra d) throws SQLException {
        List<Lancamento> l = new ArrayList<>();
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement(
                "SELECT v.insumo_id, v.fator FROM fab_insumo_vinculo v JOIN fab_insumo i ON i.id = v.insumo_id"
                        + " WHERE v.cnpj = ? AND v.codigo = ?")) {
            for (DocumentoCompra.Item it : d.itens) {
                Lancamento x = new Lancamento();
                x.item = it;
                for (String chave : new String[]{cnpj(d), "EAN"}) {
                    String cod = "EAN".equals(chave) ? (it.temEan() ? it.ean : "") : it.codigo;
                    if (cod == null || cod.isEmpty() || chave.isEmpty()) continue;
                    ps.setString(1, chave);
                    ps.setString(2, ManufaturaRepository.corta(cod, 60));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            x.insumoId = rs.getInt(1);
                            x.fator = rs.getDouble(2) > 0 ? rs.getDouble(2) : 1;
                            break;
                        }
                    }
                }
                x.lancar = x.insumoId > 0;
                l.add(x);
            }
        }
        return l;
    }

    /** Já foi lançado? (pela chave de acesso). */
    public String jaLancado(String chave) throws SQLException {
        if (chave == null || chave.isEmpty()) return null;
        try (Connection c = conexao(); PreparedStatement ps = c.prepareStatement("SELECT data_hora, usuario FROM fab_documento_compra WHERE chave = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? "em " + new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").format(rs.getTimestamp(1))
                        + " por " + ManufaturaRepository.nv(rs.getString(2)) : null;
            }
        }
    }

    /** Grava a entrada de todos os itens marcados numa transação. @return quantos itens entraram. */
    public int gravar(DocumentoCompra d, List<Lancamento> lancs, String usuario) throws SQLException {
        int n = 0;
        try (Connection c = conexao()) {
            c.setAutoCommit(false);
            try {
                if (d.chave != null && !d.chave.isEmpty() && jaLancado(c, d.chave)) throw new SQLException("Este documento (chave "
                        + d.chave + ") já entrou na Manufatura.");
                String doc = (d.documentoTexto() + " " + ManufaturaRepository.nv(d.emitente.nome)).trim();
                for (Lancamento x : lancs) {
                    if (!x.lancar) continue;
                    if (x.insumoId <= 0) throw new SQLException("Escolha o insumo do item " + x.item.descricao + " (ou desmarque).");
                    if (x.fator <= 0) throw new SQLException("Fator inválido no item " + x.item.descricao + ".");
                    double qtd = x.quantidadeInsumo(), custo = x.custoInsumo();
                    if (qtd <= 0) throw new SQLException("Quantidade zerada no item " + x.item.descricao + ".");
                    Insumo i = ManufaturaRepository.travarInsumo(c, x.insumoId);
                    double base = Math.max(i.estoque, 0);
                    double medio = base + qtd > 0 ? (base * i.custoUnitario + qtd * custo) / (base + qtd) : custo;
                    double novo = ManufaturaRepository.arred3(i.estoque + qtd);
                    try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET estoque = ?, custo_unitario = ?,"
                            + " ultimo_custo = ?, data_ultimo_custo = NOW(), fornecedor = IF(fornecedor IS NULL OR fornecedor = '', ?, fornecedor)"
                            + " WHERE id = ?")) {
                        ps.setDouble(1, novo);
                        ps.setDouble(2, ManufaturaRepository.round(medio, 4));
                        ps.setDouble(3, custo);
                        ps.setString(4, ManufaturaRepository.corta(ManufaturaRepository.nv(d.emitente.nome), 120));
                        ps.setInt(5, i.id);
                        ps.executeUpdate();
                    }
                    ManufaturaRepository.movimentoInsumo(c, i.id, "ENTRADA", qtd, custo, i.estoque, novo,
                            ManufaturaRepository.corta(doc, 80), null, usuario, ManufaturaRepository.corta("Item: " + x.item.descricao, 200));
                    ManufaturaRepository.registrarCompra(c, i.id, d.emitente.nome, cnpj(d), ManufaturaRepository.corta(doc, 80), qtd, custo,
                            d.modelo.equals("65") ? "CUPOM" : d.origem, usuario);
                    lembrar(c, cnpj(d), x.item.codigo, x.insumoId, x.fator);
                    if (x.item.temEan()) lembrar(c, "EAN", x.item.ean, x.insumoId, x.fator);
                    n++;
                }
                if (n == 0) throw new SQLException("Nenhum item marcado para entrar.");
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_documento_compra (chave, modelo, numero, serie, emissao,"
                        + " cnpj, fornecedor, valor, origem, arquivo, itens, usuario, data_hora) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    ps.setString(1, d.chave == null || d.chave.isEmpty() ? null : d.chave);
                    ps.setString(2, d.modelo);
                    ps.setInt(3, d.numero);
                    ps.setInt(4, d.serie);
                    if (d.emissao == null) ps.setNull(5, java.sql.Types.TIMESTAMP); else ps.setTimestamp(5, new Timestamp(d.emissao.getTime()));
                    ps.setString(6, cnpj(d));
                    ps.setString(7, ManufaturaRepository.corta(d.emitente.nome, 120));
                    ps.setBigDecimal(8, d.valorTotal == null ? BigDecimal.ZERO : d.valorTotal);
                    ps.setString(9, d.origem);
                    ps.setString(10, ManufaturaRepository.corta(d.arquivo, 200));
                    ps.setInt(11, n);
                    ps.setString(12, ManufaturaRepository.corta(usuario, 60));
                    ps.setTimestamp(13, new Timestamp(System.currentTimeMillis()));
                    ps.executeUpdate();
                }
                c.commit();
                return n;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static boolean jaLancado(Connection c, String chave) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM fab_documento_compra WHERE chave = ?")) {
            ps.setString(1, chave);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    private static void lembrar(Connection c, String cnpj, String codigo, int insumo, double fator) throws SQLException {
        if (cnpj == null || cnpj.isEmpty() || codigo == null || codigo.trim().isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO fab_insumo_vinculo (cnpj, codigo, insumo_id, fator) VALUES (?,?,?,?)"
                + " ON DUPLICATE KEY UPDATE insumo_id = VALUES(insumo_id), fator = VALUES(fator)")) {
            ps.setString(1, cnpj);
            ps.setString(2, ManufaturaRepository.corta(codigo.trim(), 60));
            ps.setInt(3, insumo);
            ps.setDouble(4, fator);
            ps.executeUpdate();
        }
    }

    private static String cnpj(DocumentoCompra d) {
        String s = d.emitente.cpfCnpj == null ? "" : d.emitente.cpfCnpj.replaceAll("\\D", "");
        return s.length() > 14 ? s.substring(0, 14) : s;
    }

    /** Documentos já lançados: {data, documento, fornecedor, valor, itens, origem, usuário}. */
    public List<Object[]> historico() throws SQLException {
        List<Object[]> l = new ArrayList<>();
        try (Connection c = conexao(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT data_hora, modelo, numero,"
                + " serie, fornecedor, valor, itens, origem, usuario, chave FROM fab_documento_compra ORDER BY id DESC LIMIT 300")) {
            while (rs.next()) {
                String mod = rs.getString(2);
                String tipo = "65".equals(mod) ? "NFC-e (cupom)" : "55".equals(mod) ? "NF-e" : "Outro";
                l.add(new Object[]{rs.getTimestamp(1), tipo + (rs.getInt(3) > 0 ? " " + rs.getInt(3) + "/" + rs.getInt(4) : ""),
                        ManufaturaRepository.nv(rs.getString(5)), rs.getDouble(6), rs.getInt(7), rs.getString(8),
                        ManufaturaRepository.nv(rs.getString(9)), ManufaturaRepository.nv(rs.getString(10))});
            }
        }
        return l;
    }
}
