package fiscal;

import fiscal.sefaz.MunicipioIbge;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Codigo IBGE do municipio do cliente (cMun da NF-e), guardado na coluna cadastro.cod_municipio.
 *
 * Com o BrasilNFe o codigo era resolvido por fora; emitindo direto na SEFAZ ele precisa estar no cadastro.
 * Ordem de busca: 1) pelo CEP (ViaCEP / BrasilAPI)  2) pelo nome da cidade + UF (IBGE / BrasilAPI, com cache local).
 */
public final class CodigoMunicipio {

    public static final String COLUNA = "cod_municipio";
    private static volatile boolean colunaOk;

    private CodigoMunicipio() { }

    /** Cria a coluna cadastro.cod_municipio se ainda nao existir (bancos antigos). */
    public static void garantirColuna(Connection c) {
        if (colunaOk || c == null) return;
        synchronized (CodigoMunicipio.class) {
            if (colunaOk) return;
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND LOWER(TABLE_NAME) = 'cadastro' AND LOWER(COLUMN_NAME) = ?")) {
                ps.setString(1, COLUNA);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) { colunaOk = true; return; }
                }
                try (Statement st = c.createStatement()) {
                    st.execute("ALTER TABLE cadastro ADD COLUMN " + COLUNA + " VARCHAR(7) NULL");
                }
                System.out.println("[IBGE] coluna cadastro." + COLUNA + " criada");
                colunaOk = true;
            } catch (Exception e) {
                System.err.println("[IBGE] Nao foi possivel criar cadastro." + COLUNA + ": " + e.getMessage());
            }
        }
    }

    public static boolean valido(String codigo) {
        return codigo != null && codigo.trim().matches("\\d{7}");
    }

    /**
     * Procura o codigo: primeiro pelo CEP (mais confiavel), depois pelo nome da cidade.
     * O resultado pelo CEP so vale se for da mesma UF do cadastro (evita CEP digitado errado).
     * @return codigo de 7 digitos ou "" se nao achou
     */
    public static String resolver(String cep, String cidade, String uf) {
        String u = uf == null ? "" : uf.trim().toUpperCase();
        String c = cep == null ? "" : cep.replaceAll("[^0-9]", "");
        String chave = c + "|" + (cidade == null ? "" : cidade.trim().toUpperCase()) + "|" + u;
        Long falhou = FALHAS.get(chave);
        if (falhou != null && System.currentTimeMillis() - falhou < ESPERA_MS) return "";   // sem internet: nao trava o caixa
        String r = resolverAgora(c, cidade, u);
        if (valido(r)) FALHAS.remove(chave); else FALHAS.put(chave, System.currentTimeMillis());
        return r;
    }

    /** Busca que falhou nao e repetida por 10 minutos (sem internet o caixa nao fica esperando). */
    private static final java.util.Map<String, Long> FALHAS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long ESPERA_MS = 10 * 60 * 1000L;

    private static String resolverAgora(String c, String cidade, String u) {
        if (c.length() == 8) {
            try {
                consulta.CepService.Endereco e = consulta.CepService.consultar(c);
                if (valido(e.ibge) && (u.isEmpty() || u.equals(e.uf))) return e.ibge;
            } catch (Exception ignorado) {
                // sem internet / CEP errado: tenta pelo nome
            }
        }
        if (cidade != null && !cidade.trim().isEmpty() && u.matches("[A-Z]{2}")) {
            return MunicipioIbge.codigo(cidade, u);
        }
        return "";
    }

    /** Grava o codigo no cliente. */
    public static void gravar(Connection c, int idCliente, String codigo) throws Exception {
        garantirColuna(c);
        try (PreparedStatement ps = c.prepareStatement("UPDATE cadastro SET " + COLUNA + " = ? WHERE id = ?")) {
            ps.setString(1, valido(codigo) ? codigo.trim() : null);
            ps.setInt(2, idCliente);
            ps.executeUpdate();
        }
    }

    /** Resultado do preenchimento em lote. */
    public static class Resumo {
        public int analisados, preenchidos;
        public final List<String> semCodigo = new ArrayList<>();
    }

    public interface Progresso { void passo(int feitos, int total, String cliente); }

    /**
     * Preenche o codigo IBGE de todos os clientes que ainda nao tem.
     * Pela cidade primeiro (uma consulta por UF, rapido); pelo CEP so quando o nome nao bate.
     */
    public static Resumo preencherTodos(Connection c, Progresso progresso) throws Exception {
        garantirColuna(c);
        List<Object[]> lista = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, nome, cidade, estado, cep FROM cadastro "
                     + "WHERE (" + COLUNA + " IS NULL OR " + COLUNA + " = '') "
                     + "AND ((cidade IS NOT NULL AND cidade <> '') OR (cep IS NOT NULL AND cep <> ''))")) {
            while (rs.next()) {
                lista.add(new Object[]{rs.getInt(1), nv(rs.getString(2)), nv(rs.getString(3)), nv(rs.getString(4)), nv(rs.getString(5))});
            }
        }
        Resumo r = new Resumo();
        int i = 0;
        for (Object[] l : lista) {
            i++;
            int id = (Integer) l[0];
            String nome = (String) l[1], cidade = (String) l[2], uf = ((String) l[3]).trim().toUpperCase(), cep = (String) l[4];
            if (progresso != null) progresso.passo(i, lista.size(), id + " - " + nome);
            r.analisados++;
            String cod = uf.matches("[A-Z]{2}") && !cidade.trim().isEmpty() ? MunicipioIbge.codigo(cidade, uf) : "";
            if (!valido(cod)) cod = resolver(cep, cidade, uf);
            if (valido(cod)) {
                gravar(c, id, cod);
                r.preenchidos++;
            } else {
                r.semCodigo.add(id + " - " + nome + " (" + cidade + "/" + uf + ", CEP " + cep + ")");
            }
        }
        return r;
    }

    private static String nv(String s) { return s == null ? "" : s; }
}
