package termica.conexao;

import termica.ConfigTermica;

public final class Conexoes {

    private Conexoes() {
    }

    public static Conexao criar(ConfigTermica c) {
        switch (c.modo) {
            case "USB":
                if (c.usbVid == null || c.usbVid.trim().isEmpty()) {
                    throw new IllegalStateException("Configure o VID/PID USB primeiro (menu Configurar).");
                }
                int vid = Integer.parseInt(c.usbVid.trim(), 16);
                int pid = (c.usbPid == null || c.usbPid.trim().isEmpty()) ? 0 : Integer.parseInt(c.usbPid.trim(), 16);
                return new UsbConexao(vid, pid);
            case "REDE":
                return new RedeConexao(c.ip, c.portaIp);
            case "SERIAL":
                return new SerialConexao(c.serial, c.baud);
            default:
                return new SpoolerConexao(c.impressora);
        }
    }
}
