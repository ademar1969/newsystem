package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 1.34.0 - Catálogo dos principais tipos de malte (base, especiais/caramelo, torrados, trigo e outros), o fermento
 * Ale e a fórmula CERVEJA IPA. Roda uma vez por banco; não altera o que já existe (só inclui códigos novos).
 * Cor em EBC aproximada; custo e estoque começam em zero.
 */
final class CatalogoMaltes {

    private static final String MARCA = "catalogo_maltes_ipa_v1";
    static final String BASE = "Maltes base", ESPECIAIS = "Especiais / caramelo", TORRADOS = "Torrados",
            CEREAIS = "Trigo e outros cereais";

    /** {código, nome, grupo, perfil}. */
    private static final String[][] MALTES = {
            {"MAL-PAL", "MALTE PALE ALE", BASE, "Base para Ales e IPA; levemente biscoitado (cor 5-7 EBC)"},
            {"MAL-VIE", "MALTE VIENA", BASE, "Base, dourado e maltado (cor 6-9 EBC)"},
            {"MAL-MUN", "MALTE MUNIQUE", BASE, "Base, pão e malte intenso (cor 15-25 EBC)"},
            {"MAL-CPI", "MALTE CARAPILS / DEXTRINA", ESPECIAIS, "Corpo e espuma, sem cor (cor 3-5 EBC)"},
            {"MAL-CCL", "MALTE CARAMELO CLARO", ESPECIAIS, "Caramelo leve e mel (cor 20-40 EBC)"},
            {"MAL-CME", "MALTE CARAMELO MEDIO", ESPECIAIS, "Caramelo e toffee (cor 80-120 EBC)"},
            {"MAL-CES", "MALTE CARAMELO ESCURO", ESPECIAIS, "Caramelo escuro e frutas secas (cor 150-250 EBC)"},
            {"MAL-MEL", "MALTE MELANOIDINA", ESPECIAIS, "Maltado intenso, cor âmbar (cor 60-80 EBC)"},
            {"MAL-BIS", "MALTE BISCUIT", ESPECIAIS, "Biscoito e pão tostado (cor 45-60 EBC)"},
            {"MAL-ACI", "MALTE ACIDULADO", ESPECIAIS, "Baixa o pH da mostura (cor 3-5 EBC)"},
            {"MAL-DEF", "MALTE DEFUMADO", ESPECIAIS, "Defumado (Rauch), cor clara"},
            {"MAL-CHO", "MALTE CHOCOLATE", TORRADOS, "Chocolate e café (cor 800-1000 EBC)"},
            {"MAL-BLK", "MALTE BLACK / TORRADO", TORRADOS, "Torrado intenso, cor preta (cor 1100-1400 EBC)"},
            {"MAL-CEV", "CEVADA TORRADA", TORRADOS, "Café e amargor seco, típico de Stout (cor 1000-1300 EBC)"},
            {"MAL-TRI", "MALTE DE TRIGO", CEREAIS, "Trigo claro, corpo e espuma (cor 3-5 EBC)"},
            {"MAL-TRE", "MALTE DE TRIGO ESCURO", CEREAIS, "Trigo tostado (cor 15-25 EBC)"},
            {"MAL-AVE", "AVEIA EM FLOCOS", CEREAIS, "Corpo sedoso (NEIPA, Stout)"},
            {"MAL-CEN", "MALTE DE CENTEIO", CEREAIS, "Picante e seco (cor 5-10 EBC)"},
    };

    private CatalogoMaltes() { }

    static void popular(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM fab_parametro WHERE chave = ?")) {
            ps.setString(1, MARCA);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return; }
        }
        for (String[] m : MALTES) {
            if (id(c, "fab_insumo", m[0]) > 0) continue;
            int i = ManufaturaRepository.inserirInsumoInicial(c, m[0], m[1], "MALTE", "KG", 0, 0, 0);
            grupo(c, i, m[2], "", m[3]);
        }
        int pilsen = id(c, "fab_insumo", "MAL-001");
        if (pilsen > 0) grupoSeVazio(c, pilsen, BASE, "Base clássica para Pilsen e Lager (cor 3-4 EBC)");
        if (id(c, "fab_insumo", "FER-ALE") == 0) {
            int f = ManufaturaRepository.inserirInsumoInicial(c, "FER-ALE", "FERMENTO ALE SECO (AMERICANO)", "FERMENTO", "KG", 0, 0, 0);
            grupo(c, f, "Fermentos Ale", "", "Ale americano, neutro e limpo: realça o lúpulo (IPA, APA)");
        }
        if (id(c, "fab_produto", "CRV-IPA") == 0) {
            ManufaturaRepository.Produto p = new ManufaturaRepository.Produto();
            p.codigo = "CRV-IPA";
            p.sigla = "IPA";
            p.descricao = "CERVEJA IPA";
            p.estilo = "IPA (India Pale Ale)";
            p.volumeLote = 500;
            p.rendimentoPct = 88;
            p.horasHomemLote = 14;
            p.kwhLote = 200;
            p.diasFermentacao = 8;
            p.diasMaturacao = 10;
            p.diasQuarentena = 5;
            p.diasValidade = 120;
            p.obs = "IPA de exemplo (lote de 500 L): Pale Ale com um pouco de Caramelo Claro e Carapils; Magnum no amargor,"
                    + " Cascade e Centennial no fim da fervura, Citra e Mosaic no dry hopping. Ajuste para a sua receita.";
            int pr = ManufaturaRepository.salvarProduto(c, p);
            item(c, pr, id(c, "fab_insumo", "AGU-001"), 0.70, "BRASSAGEM");
            item(c, pr, id(c, "fab_insumo", "MAL-PAL"), 110, "BRASSAGEM");
            item(c, pr, id(c, "fab_insumo", "MAL-CCL"), 8, "BRASSAGEM");
            item(c, pr, id(c, "fab_insumo", "MAL-CPI"), 5, "BRASSAGEM");
            item(c, pr, id(c, "fab_insumo", "LUP-MAG"), 0.5, "FERVURA");
            item(c, pr, id(c, "fab_insumo", "LUP-CAS"), 0.8, "FERVURA");
            item(c, pr, id(c, "fab_insumo", "LUP-CEN"), 0.8, "FERVURA");
            item(c, pr, id(c, "fab_insumo", "FER-ALE"), 0.5, "FERMENTACAO");
            item(c, pr, id(c, "fab_insumo", "LUP-CIT"), 1.5, "MATURACAO");
            item(c, pr, id(c, "fab_insumo", "LUP-MOS"), 1.0, "MATURACAO");
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fab_parametro (chave, valor, descricao) VALUES (?,1,?)")) {
            ps.setString(1, MARCA);
            ps.setString(2, "Controle interno: catálogo de maltes e fórmula IPA já cadastrados (não alterar)");
            ps.executeUpdate();
        }
    }

    private static void item(Connection c, int p, int insumo, double q, String etapa) throws SQLException {
        if (insumo > 0) ManufaturaRepository.inserirItemFormula(c, p, insumo, q, etapa);
    }

    private static void grupo(Connection c, int id, String grupo, String origem, String perfil) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET grupo = ?, origem = NULLIF(?, ''), perfil = ? WHERE id = ?")) {
            ps.setString(1, grupo);
            ps.setString(2, origem);
            ps.setString(3, perfil);
            ps.setInt(4, id);
            ps.executeUpdate();
        }
    }

    private static void grupoSeVazio(Connection c, int id, String grupo, String perfil) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET grupo = ?, perfil = ? WHERE id = ? AND (grupo IS NULL OR grupo = '')")) {
            ps.setString(1, grupo);
            ps.setString(2, perfil);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    private static int id(Connection c, String tabela, String codigo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + tabela + " WHERE codigo = ? ORDER BY id LIMIT 1")) {
            ps.setString(1, codigo);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }
}
