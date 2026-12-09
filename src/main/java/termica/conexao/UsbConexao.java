package termica.conexao;

import org.usb4java.BufferUtils;
import org.usb4java.ConfigDescriptor;
import org.usb4java.Context;
import org.usb4java.Device;
import org.usb4java.DeviceDescriptor;
import org.usb4java.DeviceHandle;
import org.usb4java.DeviceList;
import org.usb4java.EndpointDescriptor;
import org.usb4java.InterfaceDescriptor;
import org.usb4java.LibUsb;
import org.usb4java.LibUsbException;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * USB direto, SEM Windows/spooler/driver de impressora (via libusb).
 * No Windows a interface da impressora precisa estar com o driver WinUSB
 * (instale uma vez com o Zadig). No Linux/Mac funciona direto (root/udev).
 */
public class UsbConexao implements Conexao {

    private static final long TIMEOUT_MS = 5000;

    private final int vid;
    private final int pid;
    private Context ctx;
    private DeviceHandle handle;
    private int interfaceNum = -1;
    private byte endpointOut;

    public UsbConexao(int vid, int pid) {
        this.vid = vid;
        this.pid = pid;
    }

    /** Linha de listagem para o menu */
    public static class Info {
        public String vid;
        public String pid;
        public String descricao;
        public boolean impressora;
    }

    public static List<Info> listar() throws Exception {
        List<Info> r = new ArrayList<>();
        Context c = new Context();
        check(LibUsb.init(c), "Falha ao iniciar libusb");
        DeviceList lista = new DeviceList();
        try {
            check(LibUsb.getDeviceList(c, lista), "Falha ao listar dispositivos USB");
            for (Device d : lista) {
                DeviceDescriptor dd = new DeviceDescriptor();
                if (LibUsb.getDeviceDescriptor(d, dd) != LibUsb.SUCCESS) continue;
                Info i = new Info();
                i.vid = String.format("%04X", dd.idVendor() & 0xFFFF);
                i.pid = String.format("%04X", dd.idProduct() & 0xFFFF);
                i.impressora = temInterfaceImpressora(d);
                String nome = "";
                DeviceHandle h = new DeviceHandle();
                if (LibUsb.open(d, h) == LibUsb.SUCCESS) {
                    try {
                        String m = LibUsb.getStringDescriptor(h, dd.iManufacturer());
                        String p = LibUsb.getStringDescriptor(h, dd.iProduct());
                        nome = ((m == null ? "" : m) + " " + (p == null ? "" : p)).trim();
                    } catch (Exception ignored) {
                    } finally {
                        LibUsb.close(h);
                    }
                }
                i.descricao = nome.isEmpty() ? "(sem acesso ao nome - driver não é WinUSB)" : nome;
                r.add(i);
            }
        } finally {
            LibUsb.freeDeviceList(lista, true);
            LibUsb.exit(c);
        }
        return r;
    }

    private static boolean temInterfaceImpressora(Device d) {
        ConfigDescriptor cd = new ConfigDescriptor();
        if (LibUsb.getActiveConfigDescriptor(d, cd) != LibUsb.SUCCESS) return false;
        try {
            for (org.usb4java.Interface itf : cd.iface()) {
                for (InterfaceDescriptor id : itf.altsetting()) {
                    if ((id.bInterfaceClass() & 0xFF) == 7) return true;
                }
            }
        } finally {
            LibUsb.freeConfigDescriptor(cd);
        }
        return false;
    }

    @Override
    public void abrir() throws Exception {
        ctx = new Context();
        check(LibUsb.init(ctx), "Falha ao iniciar libusb");
        DeviceList lista = new DeviceList();
        try {
            check(LibUsb.getDeviceList(ctx, lista), "Falha ao listar dispositivos USB");
            Device alvo = null;
            for (Device d : lista) {
                DeviceDescriptor dd = new DeviceDescriptor();
                if (LibUsb.getDeviceDescriptor(d, dd) != LibUsb.SUCCESS) continue;
                boolean okVid = (dd.idVendor() & 0xFFFF) == vid;
                boolean okPid = pid == 0 || (dd.idProduct() & 0xFFFF) == pid;
                if (okVid && okPid) {
                    alvo = d;
                    break;
                }
            }
            if (alvo == null) {
                throw new IllegalStateException(String.format("Dispositivo USB %04X:%04X não encontrado.", vid, pid));
            }

            localizarEndpoint(alvo);

            handle = new DeviceHandle();
            int r = LibUsb.open(alvo, handle);
            if (r != LibUsb.SUCCESS) {
                handle = null;
                throw new LibUsbException("Não foi possível abrir o dispositivo. No Windows instale o driver WinUSB "
                        + "para esta impressora com o Zadig.", r);
            }
        } finally {
            LibUsb.freeDeviceList(lista, true);
        }

        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("win") && LibUsb.kernelDriverActive(handle, interfaceNum) == 1) {
            LibUsb.detachKernelDriver(handle, interfaceNum);
        }
        check(LibUsb.claimInterface(handle, interfaceNum), "Falha ao reservar a interface USB (outro programa usando?)");
    }

    private void localizarEndpoint(Device d) {
        ConfigDescriptor cd = new ConfigDescriptor();
        check(LibUsb.getActiveConfigDescriptor(d, cd), "Falha ao ler descritor de configuração");
        int ifPref = -1, ifAlt = -1;
        byte epPref = 0, epAlt = 0;
        try {
            for (org.usb4java.Interface itf : cd.iface()) {
                for (InterfaceDescriptor id : itf.altsetting()) {
                    for (EndpointDescriptor ep : id.endpoint()) {
                        boolean saida = (ep.bEndpointAddress() & LibUsb.ENDPOINT_DIR_MASK) == LibUsb.ENDPOINT_OUT;
                        boolean bulk = (ep.bmAttributes() & 0x03) == LibUsb.TRANSFER_TYPE_BULK;
                        if (!saida || !bulk) continue;
                        if ((id.bInterfaceClass() & 0xFF) == 7 && ifPref < 0) {
                            ifPref = id.bInterfaceNumber() & 0xFF;
                            epPref = ep.bEndpointAddress();
                        } else if (ifAlt < 0) {
                            ifAlt = id.bInterfaceNumber() & 0xFF;
                            epAlt = ep.bEndpointAddress();
                        }
                    }
                }
            }
        } finally {
            LibUsb.freeConfigDescriptor(cd);
        }
        if (ifPref >= 0) {
            interfaceNum = ifPref;
            endpointOut = epPref;
        } else if (ifAlt >= 0) {
            interfaceNum = ifAlt;
            endpointOut = epAlt;
        } else {
            throw new IllegalStateException("Nenhum endpoint BULK OUT encontrado neste dispositivo.");
        }
    }

    @Override
    public void enviar(byte[] dados) {
        int off = 0;
        while (off < dados.length) {
            int n = Math.min(4096, dados.length - off);
            ByteBuffer buf = BufferUtils.allocateByteBuffer(n);
            buf.put(dados, off, n);
            ((java.nio.Buffer) buf).rewind();
            IntBuffer enviados = BufferUtils.allocateIntBuffer();
            check(LibUsb.bulkTransfer(handle, endpointOut, buf, enviados, TIMEOUT_MS), "Falha ao enviar dados via USB");
            int t = enviados.get(0);
            if (t <= 0) throw new IllegalStateException("A impressora não aceitou dados (timeout).");
            off += t;
        }
    }

    @Override
    public void close() {
        try {
            if (handle != null) {
                LibUsb.releaseInterface(handle, interfaceNum);
                LibUsb.close(handle);
                handle = null;
            }
        } catch (Exception ignored) {
        }
        if (ctx != null) {
            LibUsb.exit(ctx);
            ctx = null;
        }
    }

    private static void check(int resultado, String msg) {
        if (resultado < 0) throw new LibUsbException(msg, resultado);
    }
}
