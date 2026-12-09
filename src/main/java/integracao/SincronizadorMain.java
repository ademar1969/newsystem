package integracao;

import java.util.List;

/**
 * Sincronizacao sem abrir o sistema (para o Agendador de Tarefas do Windows).
 * Rodar na pasta do sistema (onde ficam configuracao.xml e integracao.properties), com o mesmo
 * classpath do sistema (classes + jars do Maven, inclusive mysql-connector-j e mssql-jdbc):
 *
 *   java -cp "classes;lib/*" integracao.SincronizadorMain [tudo|produtos|faturamento|pendencias]
 *
 * Ver LEIA-ME-INTEGRACAO.txt (exemplo de .bat para o Agendador de Tarefas).
 * Codigo de saida: 0 = ok, 1 = houve erro.
 */
public class SincronizadorMain {

    public static void main(String[] args) {
        String oque = args.length > 0 ? args[0].trim().toLowerCase() : "tudo";
        ConfigIntegracao.carregar();
        System.out.println("[Integracao] Filial " + ConfigIntegracao.descricaoFilial() + " -> " + ConfigIntegracao.descricaoServidor()
                + " (" + oque + ")");
        IntegracaoService s = new IntegracaoService();
        boolean erro = false;
        try {
            if (s.aplicarFilialDoBanco() == null) {
                System.err.println("ERRO: o banco MySQL desta filial ainda nao tem o codigo da filial gravado. "
                        + "Abra o modulo Integracao no sistema uma vez e confirme a filial.");
                System.exit(1);
            }
            System.out.println("[Integracao] Filial pelo banco: " + ConfigIntegracao.descricaoFilial());
        } catch (Exception e) {
            System.err.println("ERRO lendo a filial do banco: " + e.getMessage());
            System.exit(1);
        }
        try {
            switch (oque) {
                case "produtos":
                    System.out.println("Produtos/estoque enviados: " + s.sincronizarProdutos());
                    break;
                case "faturamento":
                    System.out.println("Faturamento enviado: " + s.sincronizarFaturamento() + " dia(s) com venda");
                    break;
                case "pendencias":
                    List<String> l = s.resolverPendencias();
                    if (l.isEmpty()) System.out.println("Nenhuma pendencia.");
                    for (String x : l) System.out.println(x);
                    break;
                default:
                    for (String x : s.sincronizarTudo()) {
                        System.out.println(x);
                        if (x.startsWith("ERRO")) erro = true;
                    }
            }
        } catch (Exception e) {
            erro = true;
            System.err.println("ERRO: " + e.getMessage());
        }
        System.exit(erro ? 1 : 0);
    }
}
