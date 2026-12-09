package termica.conexao;

import com.fazecast.jSerialComm.SerialPort;

import java.util.ArrayList;
import java.util.List;

/** Porta serial / COM (inclusive USB-Serial virtual) */
public class SerialConexao implements Conexao {

    private final String porta;
    private final int baud;
    private SerialPort sp;

    public SerialConexao(String porta, int baud) {
        this.porta = porta;
        this.baud = baud;
    }

    public static List<String> listar() {
        List<String> r = new ArrayList<>();
        for (SerialPort p : SerialPort.getCommPorts()) {
            r.add(p.getSystemPortName() + " - " + p.getDescriptivePortName());
        }
        return r;
    }

    @Override
    public void abrir() {
        sp = SerialPort.getCommPort(porta);
        sp.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        sp.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 5000);
        if (!sp.openPort()) {
            throw new IllegalStateException("Não foi possível abrir a porta " + porta);
        }
    }

    @Override
    public void enviar(byte[] dados) {
        int off = 0;
        while (off < dados.length) {
            int n = Math.min(1024, dados.length - off);
            int w = sp.writeBytes(java.util.Arrays.copyOfRange(dados, off, off + n), n);
            if (w < 0) throw new IllegalStateException("Falha de escrita na serial");
            off += n;
        }
    }

    @Override
    public void close() {
        if (sp != null) sp.closePort();
    }
}
