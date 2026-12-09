package financeiro;

import java.util.Date;

/**
 * 1.34.0 - O que o Financeiro pede à janela principal do NewSystem (visao.TelaMenuPrincipal implementa):
 * abrir outra tela pelo código (FI01, FI02, RL06...), mensagem na barra e abrir um título.
 */
public interface TelaPrincipal {
    void executar(String codigo);

    void mensagem(String texto, int tipo);

    void abrirTitulo(String tipo, int tituloId, Date vencimento);

    void abrirPreVenda(int vendaId);
}
