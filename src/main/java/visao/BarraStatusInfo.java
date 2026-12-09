package visao;

import javax.swing.*;
import javax.swing.border.BevelBorder;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import java.awt.*;
import java.io.File;
import java.net.InetAddress;

public class BarraStatusInfo extends JPanel {

    public BarraStatusInfo() {
        setLayout(new FlowLayout(FlowLayout.LEFT, 15, 5));
        setBorder(BorderFactory.createBevelBorder(BevelBorder.LOWERED));
        setBackground(new Color(240, 240, 240));

        // 1. Dados do Usuário e Perfil (Sessão)
        String usuario = SessaoUsuario.getInstancia().getUsuario();
        int perfilNum = SessaoUsuario.getInstancia().getPerfilAcesso();
        String perfilDesc = (perfilNum == 1) ? "Administrador" : "Operador (" + perfilNum + ")";

        // 2. IP da Máquina
        String ipMaquina = obterIpLocal();

        // 3. Dados do configuracao.xml
        String infoConfig = obterInfoXML();

        // Montagem das Labels de exibição
        JLabel lblUsuario = new JLabel("<html><b>Usuário:</b> " + (usuario != null ? usuario : "N/A") + "</html>");
        JLabel lblPerfil = new JLabel("<html><b>Perfil:</b> " + perfilDesc + "</html>");
        JLabel lblIp = new JLabel("<html><b>IP Máquina:</b> " + ipMaquina + "</html>");
        JLabel lblXml = new JLabel("<html><b>BD (XML):</b> " + infoConfig + "</html>");

        add(lblUsuario);
        add(new JSeparator(JSeparator.VERTICAL));
        add(lblPerfil);
        add(new JSeparator(JSeparator.VERTICAL));
        add(lblIp);
        add(new JSeparator(JSeparator.VERTICAL));
        add(lblXml);
    }

    private String obterIpLocal() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private String obterInfoXML() {
        // servidor:porta/banco e o caminho do configuracao.xml em uso (util.Conexao)
        return util.Conexao.descricao();
    }
}