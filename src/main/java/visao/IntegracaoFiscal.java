package visao;

import javax.swing.*;
import java.awt.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.sql.CallableStatement;
import java.sql.Connection;

/**
 * Ponte entre o PDV e o sistema fiscal que já existe (NFC-e / NF-e).
 *
 * O PDV NÃO monta XML nem fala com a SEFAZ: ele só chama o procedimento do outro sistema,
 * informando o número da venda. O que chamar é definido no arquivo fiscal.properties:
 *   - nfce.comando / nfe.comando     -> executa um programa externo (exe, jar, bat...)
 *   - nfce.procedure / nfe.procedure -> executa uma stored procedure no MySQL: CALL proc(idVenda)
 *
 * Se um dia a integração mudar (ex.: chamar uma classe Java direto), altere só esta classe.
 */
public class IntegracaoFiscal {

    public enum TipoDocumento {
        NFCE("nfce", "Cupom NFC-e"),
        NFE("nfe", "NF-e");

        final String prefixo;
        final String descricao;

        TipoDocumento(String prefixo, String descricao) {
            this.prefixo = prefixo;
            this.descricao = descricao;
        }
    }

    public static void emitir(Component parent, TipoDocumento tipo, long idVenda) {
        if (cancelamento.CancelamentoRepository.estaCancelado(idVenda)) {
            JOptionPane.showMessageDialog(parent, "O pedido " + idVenda + " está CANCELADO.\nNão é possível emitir "
                    + tipo.descricao + ".", "Pedido cancelado", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (devolucao.DevolucaoRepository.ehPedidoDeTroca(idVenda)) {
            JOptionPane.showMessageDialog(parent, "O pedido " + idVenda + " é de PRODUTO EM TROCA (crédito de devolução).\n"
                    + "Não emite NFC-e / NF-e: o imposto já foi recolhido na venda original.\n"
                    + "Use apenas o Pedido (sem valor fiscal).", "Produto em troca", JOptionPane.WARNING_MESSAGE);
            return;
        }
        ConfiguracaoFiscal.recarregar(); // permite alterar o arquivo sem reiniciar o PDV
        String comando = ConfiguracaoFiscal.get(tipo.prefixo + ".comando", "");
        String procedure = ConfiguracaoFiscal.get(tipo.prefixo + ".procedure", "");

        if (!comando.isEmpty()) {
            executarComando(parent, tipo, idVenda, comando.replace("{ID_VENDA}", String.valueOf(idVenda)));
        } else if (!procedure.isEmpty()) {
            executarProcedure(parent, tipo, idVenda, procedure);
        } else {
            JOptionPane.showMessageDialog(parent,
                    "A emissão de " + tipo.descricao + " ainda não foi configurada.\n\n" +
                            "Abra o arquivo " + ConfiguracaoFiscal.ARQUIVO + " (na pasta do sistema) e preencha\n" +
                            tipo.prefixo + ".comando  ou  " + tipo.prefixo + ".procedure\n" +
                            "com o procedimento do seu sistema fiscal.",
                    "Integração Fiscal", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Executa o programa externo em segundo plano, sem travar o caixa. */
    private static void executarComando(Component parent, TipoDocumento tipo, long idVenda, String comando) {
        new SwingWorker<String, Void>() {
            int codigoSaida = -1;

            @Override
            protected String doInBackground() throws Exception {
                boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
                ProcessBuilder pb = windows
                        ? new ProcessBuilder("cmd", "/c", comando)
                        : new ProcessBuilder("sh", "-c", comando);
                pb.redirectErrorStream(true);
                Process p = pb.start();

                StringBuilder saida = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String linha;
                    while ((linha = br.readLine()) != null) {
                        saida.append(linha).append('\n');
                        System.out.println("[FISCAL " + tipo.prefixo.toUpperCase() + "] " + linha);
                    }
                }
                codigoSaida = p.waitFor();
                return saida.toString();
            }

            @Override
            protected void done() {
                try {
                    String saida = get();
                    if (codigoSaida == 0) {
                        JOptionPane.showMessageDialog(parent,
                                tipo.descricao + " do pedido " + idVenda + " enviada ao emissor fiscal.",
                                "Integração Fiscal", JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        JOptionPane.showMessageDialog(parent,
                                "O emissor fiscal retornou erro (código " + codigoSaida + ") para o pedido " + idVenda + ".\n\n" +
                                        resumir(saida),
                                "Integração Fiscal", JOptionPane.ERROR_MESSAGE);
                    }
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(parent,
                            "Não foi possível executar o emissor fiscal:\n" + e.getMessage() +
                                    "\n\nComando: " + comando,
                            "Integração Fiscal", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static void executarProcedure(Component parent, TipoDocumento tipo, long idVenda, String procedure) {
        try (Connection conn = VendaFinalizadaDAO.obterConexao();
             CallableStatement cs = conn.prepareCall("{CALL " + procedure + "(?)}")) {
            cs.setLong(1, idVenda);
            cs.execute();
            JOptionPane.showMessageDialog(parent,
                    tipo.descricao + " do pedido " + idVenda + " enviada para o procedimento " + procedure + ".",
                    "Integração Fiscal", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent,
                    "Erro ao executar o procedimento " + procedure + ":\n" + e.getMessage(),
                    "Integração Fiscal", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String resumir(String texto) {
        if (texto == null) return "";
        texto = texto.trim();
        return texto.length() > 600 ? texto.substring(texto.length() - 600) : texto;
    }
}
