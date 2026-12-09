package visao;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class EmpresaDAO {

    // Conexao pelo configuracao.xml (util.Conexao): sem usuario/senha fixos no codigo.
    private Connection conectar() throws SQLException {
        return util.Conexao.getConexao();
    }

    // =========================================================================
    // BUSCA A EMPRESA MATRIZ (Ajustado com os campos reais da sua imagem)
    // =========================================================================
    public EmpresaModel buscarEmpresaMatriz() {
        String sql = "SELECT cnpj, inscricao_estadual, razao_social, nome_fantasia, " +
                "codigo_filial, nome_filial, logradouro, bairro, uf, cep, email, ip_host_servidor " +
                "FROM empresa ORDER BY id ASC LIMIT 1";

        try (Connection conn = conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                return new EmpresaModel(
                        rs.getString("cnpj"),
                        rs.getString("inscricao_estadual"),
                        rs.getString("razao_social"),
                        rs.getString("nome_fantasia"),
                        rs.getString("codigo_filial"),
                        rs.getString("nome_filial"),
                        rs.getString("logradouro"), // Usa a coluna logradouro que está preenchida
                        rs.getString("bairro"),
                        rs.getString("uf"),
                        rs.getString("cep"),
                        rs.getString("email"),
                        rs.getString("ip_host_servidor")
                );
            }
        } catch (SQLException e) {
            System.err.println("Erro SQL ao buscar matriz: " + e.getMessage());
            e.printStackTrace();
        }
        return null;
    }

    public EmpresaModel buscarEmpresaPrincipal() {
        return buscarEmpresaMatriz();
    }

    // =========================================================================
    // MÉTODO INCLUIR
    // =========================================================================
    public boolean incluir(EmpresaModel emp) {
        String sql = "INSERT INTO empresa (cnpj, inscricao_estadual, razao_social, nome_fantasia, " +
                "codigo_filial, nome_filial, logradouro, endereco, bairro, uf, cep, email, ip_host_servidor) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, emp.getCnpj());
            stmt.setString(2, emp.getIe());
            stmt.setString(3, emp.getRazaoSocial());
            stmt.setString(4, emp.getNomeFantasia());
            stmt.setString(5, emp.getCodFilial());
            stmt.setString(6, emp.getNomeFilial());
            stmt.setString(7, emp.getLogradouro());
            stmt.setString(8, emp.getLogradouro()); // Salva também em endereco por garantia
            stmt.setString(9, emp.getBairro());
            stmt.setString(10, emp.getUf());
            stmt.setString(11, emp.getCep());
            stmt.setString(12, emp.getEmail());
            stmt.setString(13, emp.getIpHost());

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    // =========================================================================
    // MÉTODO ALTERAR
    // =========================================================================
    public boolean alterar(EmpresaModel emp) {
        String sql = "UPDATE empresa SET cnpj=?, inscricao_estadual=?, razao_social=?, nome_fantasia=?, " +
                "nome_filial=?, logradouro=?, endereco=?, bairro=?, uf=?, cep=?, email=?, ip_host_servidor=? " +
                "WHERE codigo_filial=?";

        try (Connection conn = conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, emp.getCnpj());
            stmt.setString(2, emp.getIe());
            stmt.setString(3, emp.getRazaoSocial());
            stmt.setString(4, emp.getNomeFantasia());
            stmt.setString(5, emp.getNomeFilial());
            stmt.setString(6, emp.getLogradouro());
            stmt.setString(7, emp.getLogradouro());
            stmt.setString(8, emp.getBairro());
            stmt.setString(9, emp.getUf());
            stmt.setString(10, emp.getCep());
            stmt.setString(11, emp.getEmail());
            stmt.setString(12, emp.getIpHost());
            stmt.setString(13, emp.getCodFilial());

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    // =========================================================================
    // LISTA FILIAIS PARA COMBOBOX
    // =========================================================================
    public List<FilialComboItem> listarFiliais() {
        List<FilialComboItem> lista = new ArrayList<>();
        String sql = "SELECT codigo_filial, nome_fantasia, cnpj FROM empresa ORDER BY codigo_filial";

        try (Connection conn = conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                String cod = rs.getString("codigo_filial");
                String nome = rs.getString("nome_fantasia");
                String cnpj = rs.getString("cnpj");

                if (cod != null && !cod.trim().isEmpty()) {
                    lista.add(new FilialComboItem(cod, nome, cnpj));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return lista;
    }
}