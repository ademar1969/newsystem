package termica.conexao;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Impressora com placa de rede (porta RAW 9100) */
public class RedeConexao implements Conexao {

    private final String ip;
    private final int porta;
    private Socket socket;

    public RedeConexao(String ip, int porta) {
        this.ip = ip;
        this.porta = porta;
    }

    @Override
    public void abrir() throws Exception {
        socket = new Socket();
        socket.connect(new InetSocketAddress(ip, porta), 4000);
        socket.setSoTimeout(4000);
    }

    @Override
    public void enviar(byte[] dados) throws Exception {
        OutputStream out = socket.getOutputStream();
        out.write(dados);
        out.flush();
        Thread.sleep(300);
    }

    @Override
    public void close() {
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
    }
}
