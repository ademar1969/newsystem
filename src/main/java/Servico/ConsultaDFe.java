package servico;

/**
 * Consulta à Distribuição DF-e. Implementada por DistribuicaoDFeService (SEFAZ de verdade);
 * nos testes pode ser trocada por uma SEFAZ simulada.
 */
public interface ConsultaDFe {

    /** Documentos novos a partir do último NSU recebido (máx. 50 por chamada). */
    DistribuicaoDFeService.Retorno consultarPorNSU(String ultNSU) throws Exception;

    /** Documentos de uma chave (limite da SEFAZ: 20 consultas por hora). */
    DistribuicaoDFeService.Retorno consultarPorChave(String chave) throws Exception;
}
