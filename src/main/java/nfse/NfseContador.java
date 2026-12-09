package nfse;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 1.13.1: XMLs das NFS-e do mes (autorizadas e canceladas) num ZIP para o contador. */
public final class NfseContador {

    private NfseContador() { }

    public static class Resultado {
        public File zip;
        public int autorizadas, canceladas, xmls;
        public boolean vazio() { return autorizadas + canceladas == 0; }
    }

    public static Resultado gerar(int anoMes, String cnpj, File dir) {
        Resultado r = new Resultado();
        LocalDate ini = LocalDate.of(anoMes / 100, anoMes % 100, 1);
        String doc = cnpj == null ? "" : cnpj.replaceAll("\\D", "");
        try {
            String amb = new NfseRepository().config().ambiente;
            File zip = new File(dir, "XML_NFSe_" + doc + "_" + anoMes + ".zip");
            try (Connection c = NfseRepository.conexao(); PreparedStatement ps = c.prepareStatement("SELECT numero_nfse, chave, status, xml_nfse, "
                    + "xml_cancelamento FROM nfse WHERE ambiente = ? AND data_emissao >= ? AND data_emissao < ? "
                    + "AND status IN ('AUTORIZADA','CANCELADA') ORDER BY numero_nfse");
                 ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip))) {
                ps.setString(1, amb);
                ps.setTimestamp(2, Timestamp.valueOf(ini.atStartOfDay()));
                ps.setTimestamp(3, Timestamp.valueOf(ini.plusMonths(1).atStartOfDay()));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String chave = NfseRepository.nv(rs.getString(2));
                        if (doc.length() == 14 && chave.length() == 50 && !chave.contains(doc)) continue;
                        if ("AUTORIZADA".equals(rs.getString(3))) r.autorizadas++; else r.canceladas++;
                        String xml = NfseRepository.nv(rs.getString(4));
                        if (!xml.isEmpty()) {
                            z.putNextEntry(new ZipEntry("NFSe/NFSe-" + chave + ".xml"));
                            z.write(xml.getBytes(StandardCharsets.UTF_8));
                            z.closeEntry();
                            r.xmls++;
                        }
                        String can = NfseRepository.nv(rs.getString(5));
                        if ("CANCELADA".equals(rs.getString(3)) && !can.isEmpty()) {
                            z.putNextEntry(new ZipEntry("NFSe/NFSe-" + chave + "-can.xml"));
                            z.write(can.getBytes(StandardCharsets.UTF_8));
                            z.closeEntry();
                            r.xmls++;
                        }
                    }
                }
                z.putNextEntry(new ZipEntry("RESUMO.txt"));
                z.write(("NFS-e (notas de servico) " + (anoMes % 100) + "/" + (anoMes / 100) + ": " + r.autorizadas + " autorizada(s), "
                        + r.canceladas + " cancelada(s); " + r.xmls + " XML(s)." + ("1".equals(amb) ? "" : " HOMOLOGACAO - sem valor fiscal."))
                        .getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            if (r.vazio()) zip.delete(); else r.zip = zip;
        } catch (Exception e) {
            System.err.println("[NFS-e] contador: " + e.getMessage());
        }
        return r;
    }
}
