package termica.conexao;

/** Meio de transporte dos bytes ESC/POS até a impressora */
public interface Conexao extends AutoCloseable {

    void abrir() throws Exception;

    void enviar(byte[] dados) throws Exception;

    @Override
    void close();
}
