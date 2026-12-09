package visao;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.math.BigDecimal;
import java.sql.*;
import java.text.SimpleDateFormat;

public class ImportadorProdutos {

    public static void main(String[] args) {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Selecione o arquivo de Produtos (.xls)");
        fileChooser.setFileFilter(new FileNameExtensionFilter("Arquivos Excel (*.xls)", "xls"));
        fileChooser.setCurrentDirectory(new File("C:\\temp"));

        int userSelection = fileChooser.showOpenDialog(null);

        if (userSelection != JFileChooser.APPROVE_OPTION) {
            JOptionPane.showMessageDialog(null, "Importação cancelada.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }

        File file = fileChooser.getSelectedFile();
        String[] credenciais = obterParametrosXML();

        String sql = "INSERT INTO produtos (" +
                "loja, codigo_produto, ean, descricao, preco, preco_margem, custo, margem, " +
                "unidade, ncm, cfop, grupo, fornecedor, estoque_minimo, estoque_maximo, " +
                "saldo_estoque, aliq_icms, aliq_ipi, aliq_pis, aliq_cofins, data_cadastro, estoque) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        // Carrega o ficheiro em bytes primeiro para evitar o erro "Block not found" da POI
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());

            try (Connection conn = DriverManager.getConnection(credenciais[0], credenciais[1], credenciais[2]);
                 PreparedStatement stmt = conn.prepareStatement(sql);
                 ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
                 Workbook workbook = new HSSFWorkbook(bais)) {

                conn.setAutoCommit(false);
                Sheet sheet = workbook.getSheetAt(0);

                // Mapeamento dos índices das colunas na planilha produtos.xls
                int colLoja = 1;          // loja
                int colCodigo = 2;        // produto
                int colPreco = 4;         // preco
                int colFator = 6;         // fator -> margem
                int colCusto = 8;         // custo
                int colUnidade = 21;      // un -> unidade
                int colAliqIcms = 26;     // AliqICMS
                int colAliqIpi = 27;      // AliqIPI
                int colAliqPis = 28;      // AliqPIS
                int colAliqCofins = 29;   // AliqCofins
                int colNcm = 30;          // NCM
                int colEan = 33;          // ean13
                int colFabricante = 39;   // fabricante -> fornecedor
                int colPrecoFator = 49;   // precofator -> preco_margem
                int colCfop = 65;         // cfop
                int colEstMinimo = 77;    // estMinimo
                int colEstMaximo = 78;    // estMaximo
                int colDescricao = 86;    // descricao
                int colDataCad = 90;      // datacad
                int colGrupo = 96;        // grupo
                int colSaldoEst = 97;     // saldoestoque
                int colEstoque = 89;      // estoqueNumerico

                int importados = 0;
                int ignorados = 0;

                for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                    Row row = sheet.getRow(i);
                    if (row == null) continue;

                    try {
                        String descricao = getValString(row.getCell(colDescricao));
                        if (descricao == null || descricao.trim().isEmpty()) {
                            ignorados++;
                            continue;
                        }

                        // 1. loja
                        stmt.setObject(1, getValInteger(row.getCell(colLoja)), Types.INTEGER);
                        // 2. codigo_produto
                        stmt.setObject(2, getValLong(row.getCell(colCodigo)), Types.BIGINT);
                        // 3. ean
                        stmt.setString(3, truncar(getValString(row.getCell(colEan)), 20));
                        // 4. descricao
                        stmt.setString(4, truncar(descricao, 255));
                        // 5. preco
                        stmt.setBigDecimal(5, getValDecimal(row.getCell(colPreco)));
                        // 6. preco_margem
                        stmt.setBigDecimal(6, getValDecimal(row.getCell(colPrecoFator)));
                        // 7. custo
                        stmt.setBigDecimal(7, getValDecimal(row.getCell(colCusto)));
                        // 8. margem
                        stmt.setBigDecimal(8, getValDecimal(row.getCell(colFator)));
                        // 9. unidade
                        stmt.setString(9, truncar(getValString(row.getCell(colUnidade)), 10));
                        // 10. ncm
                        stmt.setString(10, truncar(getValString(row.getCell(colNcm)), 15));
                        // 11. cfop
                        stmt.setString(11, truncar(getValString(row.getCell(colCfop)), 10));
                        // 12. grupo
                        stmt.setString(12, truncar(getValString(row.getCell(colGrupo)), 100));
                        // 13. fornecedor
                        stmt.setString(13, truncar(getValString(row.getCell(colFabricante)), 150));
                        // 14. estoque_minimo
                        stmt.setBigDecimal(14, getValDecimal(row.getCell(colEstMinimo)));
                        // 15. estoque_maximo
                        stmt.setBigDecimal(15, getValDecimal(row.getCell(colEstMaximo)));
                        // 16. saldo_estoque
                        stmt.setBigDecimal(16, getValDecimal(row.getCell(colSaldoEst)));
                        // 17. aliq_icms
                        stmt.setBigDecimal(17, getValDecimal(row.getCell(colAliqIcms)));
                        // 18. aliq_ipi
                        stmt.setBigDecimal(18, getValDecimal(row.getCell(colAliqIpi)));
                        // 19. aliq_pis
                        stmt.setBigDecimal(19, getValDecimal(row.getCell(colAliqPis)));
                        // 20. aliq_cofins
                        stmt.setBigDecimal(20, getValDecimal(row.getCell(colAliqCofins)));
                        // 21. data_cadastro
                        stmt.setDate(21, getValDate(row.getCell(colDataCad)));
                        // 22. estoque
                        Double valEst = getValDouble(row.getCell(colEstoque));
                        if (valEst != null) {
                            stmt.setDouble(22, valEst);
                        } else {
                            stmt.setNull(22, Types.DOUBLE);
                        }

                        stmt.addBatch();
                        importados++;

                        if (importados % 500 == 0) {
                            stmt.executeBatch();
                        }

                    } catch (Exception e) {
                        ignorados++;
                    }
                }

                stmt.executeBatch();
                conn.commit();

                JOptionPane.showMessageDialog(null,
                        "Importação Concluída com Sucesso!\n" +
                                "Registros Importados: " + importados + "\n" +
                                "Registros Ignorados: " + ignorados,
                        "Sucesso",
                        JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(null, "Erro na importação: " + e.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
            e.printStackTrace();
        }
    }

    private static String getValString(Cell cell) {
        if (cell == null) return null;
        if (cell.getCellType() == CellType.STRING) {
            return cell.getStringCellValue().trim();
        } else if (cell.getCellType() == CellType.NUMERIC) {
            DataFormatter formatter = new DataFormatter();
            return formatter.formatCellValue(cell).trim();
        }
        return null;
    }

    private static Integer getValInteger(Cell cell) {
        Double d = getValDouble(cell);
        return d != null ? d.intValue() : null;
    }

    private static Long getValLong(Cell cell) {
        Double d = getValDouble(cell);
        return d != null ? d.longValue() : null;
    }

    private static Double getValDouble(Cell cell) {
        if (cell == null) return null;
        if (cell.getCellType() == CellType.NUMERIC) {
            return cell.getNumericCellValue();
        } else if (cell.getCellType() == CellType.STRING) {
            try {
                return Double.parseDouble(cell.getStringCellValue().trim().replace(",", "."));
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static BigDecimal getValDecimal(Cell cell) {
        Double d = getValDouble(cell);
        return d != null ? BigDecimal.valueOf(d) : BigDecimal.ZERO;
    }

    private static java.sql.Date getValDate(Cell cell) {
        if (cell == null) return null;
        try {
            if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                return new java.sql.Date(cell.getDateCellValue().getTime());
            } else if (cell.getCellType() == CellType.STRING) {
                String strDate = cell.getStringCellValue().trim();
                if (!strDate.isEmpty()) {
                    SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
                    java.util.Date parsed = sdf.parse(strDate);
                    return new java.sql.Date(parsed.getTime());
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String truncar(String valor, int max) {
        if (valor == null || valor.trim().isEmpty()) return null;
        return valor.length() > max ? valor.substring(0, max) : valor;
    }

    private static String[] obterParametrosXML() {
        // Antes lia so a tag <host> (com <servidor> conectava em localhost)
        String url = util.Conexao.getUrl() + "&sessionVariables=sql_mode=''";
        return new String[]{url, util.Conexao.getUsuario(), util.Conexao.getSenha()};
    }
}