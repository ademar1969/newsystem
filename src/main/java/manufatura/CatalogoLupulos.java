package manufatura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 1.34.0 - Catálogo inicial dos principais lúpulos cervejeiros, por grupo (região) e país de origem, e duas fórmulas
 * variantes da Pilsen. Roda uma vez por banco (marca em fab_parametro) e não mexe no que já existe: cada lúpulo só é
 * incluído se o código ainda não estiver cadastrado. Custo e estoque começam em zero: informe pela Entrada (compra)
 * ou pela importação das notas.
 */
final class CatalogoLupulos {

    private static final String MARCA = "catalogo_lupulos_v1";

    static final String OCEANIA = "Oceania (Austrália e Nova Zelândia)", EUA = "Estados Unidos (americanos)",
            ALEMANHA = "Alemanha (nobres e de amargor)", TCHECA = "República Tcheca (nobres)",
            INGLATERRA = "Reino Unido (ingleses)", BRASIL = "Brasil (cultivo nacional)";

    /** {código, nome, grupo, país, perfil}. */
    private static final String[][] LUPULOS = {
            {"LUP-GAL", "LUPULO GALAXY (PELLET)", OCEANIA, "Austrália", "Altíssimo teor de óleos: maracujá, pêssego e cítricos"},
            {"LUP-VIC", "LUPULO VIC SECRET (PELLET)", OCEANIA, "Austrália", "Abacaxi, maracujá e resinoso"},
            {"LUP-ELL", "LUPULO ELLA (PELLET)", OCEANIA, "Austrália", "Floral e anis; tropical no dry hopping"},
            {"LUP-NEL", "LUPULO NELSON SAUVIN (PELLET)", OCEANIA, "Nova Zelândia", "Vinho branco (Sauvignon Blanc), groselha e frutas tropicais"},
            {"LUP-MOT", "LUPULO MOTUEKA (PELLET)", OCEANIA, "Nova Zelândia", "Limão fresco (mojito) e frutas tropicais suaves"},
            {"LUP-RIW", "LUPULO RIWAKA (PELLET)", OCEANIA, "Nova Zelândia", "Grapefruit e maracujá intensos"},
            {"LUP-CIT", "LUPULO CITRA (PELLET)", EUA, "Estados Unidos", "Cítricos, maracujá, lichia e manga"},
            {"LUP-CAS", "LUPULO CASCADE (PELLET)", EUA, "Estados Unidos", "Floral, grapefruit e pinho"},
            {"LUP-CEN", "LUPULO CENTENNIAL (PELLET)", EUA, "Estados Unidos", "Floral, limão e cítrico"},
            {"LUP-SIM", "LUPULO SIMCOE (PELLET)", EUA, "Estados Unidos", "Pinho, maracujá e terroso"},
            {"LUP-MOS", "LUPULO MOSAIC (PELLET)", EUA, "Estados Unidos", "Mirtilo, manga, tropical e pinho"},
            {"LUP-AMA", "LUPULO AMARILLO (PELLET)", EUA, "Estados Unidos", "Laranja, cítrico e floral"},
            {"LUP-CTZ", "LUPULO COLUMBUS / CTZ (PELLET)", EUA, "Estados Unidos", "Amargor alto, resinoso e picante"},
            {"LUP-MAG", "LUPULO MAGNUM (PELLET)", ALEMANHA, "Alemanha", "Amargor limpo e suave (alto alfa)"},
            {"LUP-HAL", "LUPULO HALLERTAUER MITTELFRUH (PELLET)", ALEMANHA, "Alemanha", "Nobre: floral, especiado e herbal"},
            {"LUP-TET", "LUPULO TETTNANGER (PELLET)", ALEMANHA, "Alemanha", "Nobre: floral e herbal"},
            {"LUP-PER", "LUPULO PERLE (PELLET)", ALEMANHA, "Alemanha", "Menta, especiado e floral"},
            {"LUP-SAP", "LUPULO SAPHIR (PELLET)", ALEMANHA, "Alemanha", "Cítrico suave e frutado"},
            {"LUP-EKG", "LUPULO EAST KENT GOLDINGS (PELLET)", INGLATERRA, "Reino Unido", "Mel, terroso, floral e especiado"},
            {"LUP-FUG", "LUPULO FUGGLE (PELLET)", INGLATERRA, "Reino Unido", "Terroso, amadeirado e herbal"},
            {"LUP-CAB", "LUPULO CASCADE BRASILEIRO (PELLET)", BRASIL, "Brasil", "Cultivo nacional: floral e cítrico"},
            {"LUP-CHB", "LUPULO CHINOOK BRASILEIRO (PELLET)", BRASIL, "Brasil", "Cultivo nacional: pinho, grapefruit e especiado"},
    };

    private CatalogoLupulos() { }

    static void popular(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM fab_parametro WHERE chave = ?")) {
            ps.setString(1, MARCA);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return; }
        }
        for (String[] l : LUPULOS) {
            if (idPorCodigo(c, "fab_insumo", l[0]) > 0) continue;
            int id = ManufaturaRepository.inserirInsumoInicial(c, l[0], l[1], "LUPULO", "KG", 0, 0, 0);
            atualizarOrigem(c, id, l[2], l[3], l[4]);
        }
        // o Saaz da fórmula básica
        int saaz = idPorCodigo(c, "fab_insumo", "LUP-001");
        if (saaz > 0) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET origem = ?, grupo = ?, perfil = ?"
                    + " WHERE id = ? AND (origem IS NULL OR origem = '')")) {
                ps.setString(1, "República Tcheca");
                ps.setString(2, TCHECA);
                ps.setString(3, "Nobre: terroso, herbal e especiado (clássico da Pilsen)");
                ps.setInt(4, saaz);
                ps.executeUpdate();
            }
        }

        int agua = idPorCodigo(c, "fab_insumo", "AGU-001"), malte = idPorCodigo(c, "fab_insumo", "MAL-001"),
                fermento = idPorCodigo(c, "fab_insumo", "FER-001");
        int galaxy = idPorCodigo(c, "fab_insumo", "LUP-GAL"), nelson = idPorCodigo(c, "fab_insumo", "LUP-NEL"),
                citra = idPorCodigo(c, "fab_insumo", "LUP-CIT"), magnum = idPorCodigo(c, "fab_insumo", "LUP-MAG");

        if (idPorCodigo(c, "fab_produto", "CRV-PIL-OCE") == 0) {
            int p = produto(c, "CRV-PIL-OCE", "CERVEJA PILSEN - LUPULO OCEANIA (GALAXY)",
                    "Pilsen com lúpulos da Oceania: Galaxy no fim da fervura e no dry hopping, toque de Nelson Sauvin.");
            base(c, p, agua, malte, fermento);
            item(c, p, galaxy, 0.5, "FERVURA");
            item(c, p, galaxy, 1.0, "MATURACAO");
            item(c, p, nelson, 0.5, "MATURACAO");
        }
        if (idPorCodigo(c, "fab_produto", "CRV-PIL-CIT") == 0) {
            int p = produto(c, "CRV-PIL-CIT", "CERVEJA PILSEN - LUPULO CITRA E MAGNUM",
                    "Pilsen com Magnum para o amargor (início da fervura) e Citra no aroma (fim da fervura e dry hopping).");
            base(c, p, agua, malte, fermento);
            item(c, p, magnum, 0.3, "FERVURA");
            item(c, p, citra, 0.6, "FERVURA");
            item(c, p, citra, 1.0, "MATURACAO");
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fab_parametro (chave, valor, descricao) VALUES (?,1,?)")) {
            ps.setString(1, MARCA);
            ps.setString(2, "Controle interno: catálogo de lúpulos já cadastrado (não alterar)");
            ps.executeUpdate();
        }
    }

    /**
     * Preço de referência (R$/kg, pellet, pacote de 1 kg) pesquisado em lojas brasileiras em 09/12/2026, só para ter uma
     * ideia do custo: vai para o "valor digitado" dos lúpulos que ainda não têm valor digitado. Os outros ficam em zero
     * (sem preço encontrado). Confira com o seu fornecedor.
     */
    private static final Object[][] PRECOS = {
            {"LUP-CIT", 430.0, "Citra: R$ 408 a 515/kg (Piquiri, Brewhead, Mercado Livre)"},
            {"LUP-CAS", 320.0, "Cascade: R$ 270 a 375/kg (Brewhead, Mercado Livre)"},
            {"LUP-MAG", 276.0, "Magnum: R$ 276/kg (Mercado Livre)"},
            {"LUP-MOS", 450.0, "Mosaic: R$ 450/kg (Mercado Livre)"},
            {"LUP-GAL", 850.0, "Galaxy: R$ 0,85/g = R$ 850/kg (Lamas Brewshop)"},
            {"LUP-NEL", 740.0, "Nelson Sauvin: R$ 644 a 834/kg (Indupropil, Mercado Livre)"},
            {"LUP-001", 180.0, "Saaz brasileiro (BR-Saaz): R$ 149 a 215/kg (Mercado Livre); o importado costuma ser mais caro"},
    };

    static void precosReferencia(Connection c) throws SQLException {
        String marca = "precos_referencia_lupulos_v1";
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM fab_parametro WHERE chave = ?")) {
            ps.setString(1, marca);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return; }
        }
        for (Object[] p : PRECOS) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET custo_digitado = ?, obs_custo = ?"
                    + " WHERE codigo = ? AND custo_digitado = 0")) {
                ps.setDouble(1, (Double) p[1]);
                ps.setString(2, "Referência 09/12/2026, pellet 1 kg - " + p[2]);
                ps.setString(3, (String) p[0]);
                ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO fab_parametro (chave, valor, descricao) VALUES (?,1,?)")) {
            ps.setString(1, marca);
            ps.setString(2, "Controle interno: preços de referência dos lúpulos já gravados (não alterar)");
            ps.executeUpdate();
        }
    }

    private static void base(Connection c, int p, int agua, int malte, int fermento) throws SQLException {
        item(c, p, agua, 0.65, "BRASSAGEM");
        item(c, p, malte, 100, "BRASSAGEM");
        item(c, p, fermento, 0.5, "FERMENTACAO");
    }

    private static void item(Connection c, int p, int insumo, double qtd, String etapa) throws SQLException {
        if (insumo > 0) ManufaturaRepository.inserirItemFormula(c, p, insumo, qtd, etapa);
    }

    private static int produto(Connection c, String cod, String desc, String obs) throws SQLException {
        ManufaturaRepository.Produto p = new ManufaturaRepository.Produto();
        p.codigo = cod;
        p.sigla = cod.substring(cod.lastIndexOf('-') + 1);
        p.descricao = desc;
        p.estilo = "Pilsen / Lager";
        p.volumeLote = 500;
        p.rendimentoPct = 92;
        p.horasHomemLote = 12;
        p.kwhLote = 180;
        p.diasFermentacao = 7;
        p.diasMaturacao = 14;
        p.diasQuarentena = 7;
        p.diasValidade = 180;
        p.obs = obs + " Lote de 500 L: ajuste as quantidades para a sua receita.";
        return ManufaturaRepository.salvarProduto(c, p);
    }

    private static void atualizarOrigem(Connection c, int id, String grupo, String origem, String perfil) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE fab_insumo SET grupo = ?, origem = ?, perfil = ? WHERE id = ?")) {
            ps.setString(1, grupo);
            ps.setString(2, origem);
            ps.setString(3, perfil);
            ps.setInt(4, id);
            ps.executeUpdate();
        }
    }

    private static int idPorCodigo(Connection c, String tabela, String codigo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + tabela + " WHERE codigo = ? ORDER BY id LIMIT 1")) {
            ps.setString(1, codigo);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }

    /** Grupos para o filtro da tela. */
    static String[] grupos() { return new String[]{OCEANIA, EUA, ALEMANHA, TCHECA, INGLATERRA, BRASIL}; }

}
