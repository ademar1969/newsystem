package util;

/**
 * Mantida por compatibilidade: os dados vem de util.Conexao, que localiza o configuracao.xml
 * na pasta do sistema e aceita <servidor> ou <host>.
 */
public class ConfiguracaoXML {

    public ConfiguracaoXML() { }

    /** O caminho informado e ignorado: vale o configuracao.xml localizado por util.Conexao. */
    public void carregarConfiguracao(String caminhoXml) {
        Conexao.carregar();
    }

    public String getUrlJdbc() { return Conexao.getUrl(); }
    public String getUsuario() { return Conexao.getUsuario(); }
    public String getSenha() { return Conexao.getSenha(); }
    public String getServidor() { return Conexao.getServidor(); }
    public String getPorta() { return Conexao.getPorta(); }
    public String getNomeBanco() { return Conexao.getNomeBanco(); }
}
