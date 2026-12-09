package termica.conexao;

import javax.print.Doc;
import javax.print.DocFlavor;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.SimpleDoc;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Envia os bytes ESC/POS CRUS (datatype RAW) para a fila do Windows.
 * O Windows NÃO renderiza nada: o driver instalado (Epson, Generic/Text Only, etc.)
 * apenas repassa os bytes para a porta USB. Por isso funciona mesmo com driver "errado".
 */
public class SpoolerConexao implements Conexao {

    private final String nome;
    private PrintService servico;

    public SpoolerConexao(String nome) {
        this.nome = nome;
    }

    public static List<String> listar() {
        List<String> r = new ArrayList<>();
        for (PrintService s : PrintServiceLookup.lookupPrintServices(null, null)) {
            r.add(s.getName());
        }
        return r;
    }

    @Override
    public void abrir() {
        PrintService[] todos = PrintServiceLookup.lookupPrintServices(null, null);
        for (PrintService s : todos) {
            if (s.getName().equalsIgnoreCase(nome)) {
                servico = s;
                return;
            }
        }
        for (PrintService s : todos) {
            if (s.getName().toLowerCase().contains(nome.toLowerCase())) {
                servico = s;
                return;
            }
        }
        throw new IllegalStateException("Impressora '" + nome + "' não encontrada no Windows. Disponíveis: " + listar());
    }

    @Override
    public void enviar(byte[] dados) throws Exception {
        Doc doc = new SimpleDoc(new ByteArrayInputStream(dados), DocFlavor.INPUT_STREAM.AUTOSENSE, null);
        servico.createPrintJob().print(doc, null);
    }

    @Override
    public void close() {
    }
}
