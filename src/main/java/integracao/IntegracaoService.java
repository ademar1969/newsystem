package integracao;

import integracao.Modelos.ItemTransferencia;
import integracao.Modelos.ProdutoIntegrado;
import integracao.Modelos.ProdutoLocal;
import integracao.Modelos.Transferencia;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regras da integracao entre filiais.
 *
 * O MySQL da filial e o MSSQL integrador nao participam da mesma transacao, entao cada operacao
 * e feita em etapas, e o que ficou pela metade e terminado por resolverPendencias():
 *
 * ENVIO (filial de origem)
 *   1. integrador: grava a ficha como RASCUNHO (+ cadastro dos produtos)
 *   2. MySQL local: baixa o estoque + ficha de movimento + marca "SAIDA aplicada"   (uma transacao)
 *      - se falhar: a ficha vira CANCELADA no integrador
 *   3. integrador: ficha ENVIADA + movimentos + saldo            (se falhar, a pendencia termina depois)
 *
 * RECEBIMENTO (filial de destino)
 *   1. integrador: ENVIADA -> RECEBENDO (so um terminal consegue)
 *   2. MySQL local: cadastra produtos que faltam, entra no estoque, movimento, "ENTRADA aplicada"
 *      - se falhar: volta para ENVIADA
 *   3. integrador: quantidades recebidas + RECEBIDA / RECEBIDA_DIVERGENCIA + movimentos + saldo
 */
public class IntegracaoService {

    private final RepositorioFilial local = new RepositorioFilial();
    private final RepositorioIntegrador integ = new RepositorioIntegrador();

    public RepositorioFilial local() { return local; }
    public RepositorioIntegrador integrador() { return integ; }

    /**
     * O codigo da filial vale o que estiver gravado no MySQL da filial (int_config); o integracao.properties
     * e so o valor inicial. Retorna: null = banco ainda sem filial gravada; senao a descricao aplicada.
     */
    public String aplicarFilialDoBanco() throws Exception {
        ConfigIntegracao.carregar();
        String[] f = local.filialDoBanco();
        if (f == null) return null;
        int cod = Integer.parseInt(f[0]);
        if (cod != ConfigIntegracao.FILIAL || !f[1].equals(ConfigIntegracao.FILIAL_NOME)) {
            ConfigIntegracao.FILIAL = cod;
            ConfigIntegracao.FILIAL_NOME = f[1];
            try { ConfigIntegracao.salvar(); } catch (Exception ignorado) { }
        }
        return ConfigIntegracao.descricaoFilial();
    }

    /** Define a filial deste banco (MySQL) e deste computador (arquivo). */
    public void definirFilial(int filial, String nome) throws Exception {
        local.gravarFilialNoBanco(filial, nome);
        ConfigIntegracao.FILIAL = filial;
        ConfigIntegracao.FILIAL_NOME = nome == null ? "" : nome.trim();
        ConfigIntegracao.salvar();
    }

    // =====================================================================
    // PRODUTOS / ESTOQUE
    // =====================================================================
    /** Envia cadastro + saldo de todos os produtos desta filial. Retorna a quantidade. */
    public int sincronizarProdutos() throws Exception {
        ConfigIntegracao.carregar();
        List<ProdutoLocal> l = local.listarProdutos();
        try {
            integ.sincronizarProdutos(l);
            integ.log("PRODUTOS", l.size(), true, "Cadastro e estoque enviados");
        } catch (Exception e) {
            integ.log("PRODUTOS", l.size(), false, e.getMessage());
            throw e;
        }
        return l.size();
    }

    /** Produtos desta filial marcando se existem na filial destino e o saldo de la. */
    public List<ProdutoLocal> produtosComDestino(int filialDestino) throws Exception {
        List<ProdutoLocal> l = local.listarProdutos();
        Map<String, BigDecimal> destino = integ.produtosDaFilial(filialDestino);
        for (ProdutoLocal p : l) {
            p.existeNoDestino = destino.containsKey(p.chave);
            p.saldoDestino = destino.get(p.chave);
        }
        return l;
    }

    // =====================================================================
    // ENVIO
    // =====================================================================
    public static class ResultadoEnvio {
        public int id;
        public boolean concluido;
        public String aviso = "";
    }

    public ResultadoEnvio enviar(int destino, List<ItemTransferencia> itens, List<ProdutoLocal> produtos, boolean soCadastro,
                                 String observacao, String usuario) throws Exception {
        ConfigIntegracao.carregar();
        if (destino == ConfigIntegracao.FILIAL) throw new Exception("A filial de destino é esta mesma filial.");
        if (itens.isEmpty()) throw new Exception("A ficha não tem itens.");
        Set<String> chaves = new LinkedHashSet<>();
        for (ItemTransferencia it : itens) {
            if (!chaves.add(it.chave)) throw new Exception("Produto repetido na ficha: " + it.descricao);
            if (!soCadastro && (it.qtdEnviada == null || it.qtdEnviada.signum() <= 0))
                throw new Exception("Quantidade inválida: " + it.descricao);
        }
        Transferencia t = new Transferencia();
        t.tipo = soCadastro ? "CADASTRO" : "TRANSFERENCIA";
        t.filialOrigem = ConfigIntegracao.FILIAL;
        t.filialDestino = destino;
        t.observacao = observacao;
        t.usuarioEnvio = usuario;
        BigDecimal total = BigDecimal.ZERO;
        for (ItemTransferencia it : itens) {
            if (soCadastro) it.qtdEnviada = BigDecimal.ZERO;
            total = total.add(it.qtdEnviada.multiply(it.custoUnitario));
            t.itens.add(it);
        }
        t.valorTotal = total;

        ResultadoEnvio r = new ResultadoEnvio();
        r.id = integ.criarTransferencia(t, produtos);
        try {
            local.aplicarSaida(r.id, itens, soCadastro, usuario);
        } catch (Exception e) {
            try {
                integ.trocarStatus(r.id, "RASCUNHO", "CANCELADA", "OBSERVACAO = LEFT(COALESCE(OBSERVACAO,'') + ' | CANCELADA: ' + ?, 500)",
                        Modelos.corta(e.getMessage(), 200));
            } catch (Exception ignorado) { }
            throw e;
        }
        try {
            finalizarEnvio(r.id);
            r.concluido = true;
        } catch (Exception e) {
            r.aviso = "O estoque desta filial JÁ FOI BAIXADO, mas o integrador não confirmou o envio (" + e.getMessage() + ").\n"
                    + "A ficha será liberada para a filial " + destino + " automaticamente na próxima sincronização "
                    + "(ou em 'Sincronização > Resolver pendências').";
        }
        return r;
    }

    private void finalizarEnvio(int id) throws Exception {
        String st = integ.status(id);
        if ("RASCUNHO".equals(st)) integ.trocarStatus(id, "RASCUNHO", "ENVIADA", "DATA_ENVIO = GETDATE()");
        enviarMovimentosPendentes();
        atualizarSaldosDaTransferencia(id, "'TRANSF_SAIDA','CADASTRO'");
        local.marcarConcluida(id, "SAIDA");
    }

    // =====================================================================
    // RECEBIMENTO
    // =====================================================================
    public static class ResultadoRecebimento {
        public boolean concluido;
        public int produtosNovos;
        public String aviso = "";
    }

    public ResultadoRecebimento receber(Transferencia t, String usuario, String obs) throws Exception {
        ConfigIntegracao.carregar();
        if (t.filialDestino != ConfigIntegracao.FILIAL)
            throw new Exception("Esta transferência é para a filial " + t.filialDestino + ", não para esta filial (" + ConfigIntegracao.FILIAL + ").");
        for (ItemTransferencia it : t.itens) {
            if (it.qtdRecebida == null || it.qtdRecebida.signum() < 0) throw new Exception("Quantidade recebida inválida: " + it.descricao);
        }
        if (!integ.trocarStatus(t.id, "ENVIADA", "RECEBENDO", "USUARIO_RECEBIMENTO = ?, DATA_RECEBIMENTO = GETDATE()", Modelos.corta(usuario, 60))) {
            throw new Exception("A transferência " + t.id + " não está mais disponível (já recebida ou em recebimento em outro terminal). Atualize a lista.");
        }
        List<String> chaves = new ArrayList<>();
        for (ItemTransferencia it : t.itens) chaves.add(it.chave);
        Map<String, ProdutoIntegrado> cadastro;
        try {
            cadastro = integ.produtosIntegrados(chaves);
            local.aplicarEntrada(t.id, t.itens, cadastro, usuario);
        } catch (Exception e) {
            try { integ.trocarStatus(t.id, "RECEBENDO", "ENVIADA", "USUARIO_RECEBIMENTO = NULL, DATA_RECEBIMENTO = NULL"); } catch (Exception ignorado) { }
            throw e;
        }
        ResultadoRecebimento r = new ResultadoRecebimento();
        for (ItemTransferencia it : t.itens) if (it.produtoNovoDestino) r.produtosNovos++;
        try {
            integ.concluirRecebimento(t.id, t.itens, usuario, obs);
            enviarMovimentosPendentes();
            atualizarSaldosDaTransferencia(t.id, "'TRANSF_ENTRADA','CADASTRO'");
            local.marcarConcluida(t.id, "ENTRADA");
            r.concluido = true;
        } catch (Exception e) {
            r.aviso = "O estoque desta filial JÁ FOI ATUALIZADO, mas o integrador não confirmou o recebimento (" + e.getMessage() + ").\n"
                    + "Será confirmado automaticamente na próxima sincronização (ou em 'Resolver pendências').";
        }
        return r;
    }

    private void atualizarSaldosDaTransferencia(int id, String tipos) throws Exception {
        Set<String> ch = new LinkedHashSet<>();
        for (RepositorioFilial.MovimentoLocal m : local.movimentosDaTransferencia(id, tipos)) ch.add(m.m.chave);
        integ.atualizarSaldos(local.saldos(ch));
    }

    // =====================================================================
    // PENDENCIAS
    // =====================================================================
    public int enviarMovimentosPendentes() throws Exception {
        List<RepositorioFilial.MovimentoLocal> l = local.movimentosNaoEnviados();
        if (l.isEmpty()) return 0;
        integ.inserirMovimentos(l);
        local.marcarMovimentosEnviados(l);
        return l.size();
    }

    /** Termina o que ficou pela metade. Retorna um resumo do que foi feito. */
    public List<String> resolverPendencias() throws Exception {
        ConfigIntegracao.carregar();
        List<String> feito = new ArrayList<>();
        // 1) aplicadas aqui e nao concluidas no integrador
        for (Object[] a : local.aplicadasPendentes()) {
            int id = (Integer) a[0];
            String tipo = (String) a[1];
            if (RepositorioFilial.APLICADO_INVENTARIO.equals(tipo)) {   // 1.33.0: inventario do Painel (nao e transferencia)
                String r = confirmarInventarioAplicado(id);
                if (r != null) feito.add(r);
                continue;
            }
            String st = integ.status(id);
            if ("SAIDA".equals(tipo)) {
                if ("RASCUNHO".equals(st) || "ENVIADA".equals(st) || (st != null && st.startsWith("RECEB"))) {
                    finalizarEnvio(id);
                    feito.add("Transferência " + id + ": envio confirmado no integrador.");
                } else {
                    feito.add("Transferência " + id + ": baixada aqui mas está " + st + " no integrador — CONFERIR.");
                }
            } else {
                if ("RECEBENDO".equals(st)) {
                    Transferencia t = integ.carregar(id);
                    Map<String, RepositorioFilial.MovimentoLocal> porChave = new HashMap<>();
                    for (RepositorioFilial.MovimentoLocal m : local.movimentosDaTransferencia(id, "'TRANSF_ENTRADA','CADASTRO'")) porChave.put(m.m.chave, m);
                    for (ItemTransferencia it : t.itens) {
                        RepositorioFilial.MovimentoLocal m = porChave.get(it.chave);
                        it.qtdRecebida = m == null ? BigDecimal.ZERO : m.m.quantidade;
                        it.produtoNovoDestino = m != null && m.produtoNovo;
                        it.controleLocal = m == null ? 0 : m.controle;
                    }
                    integ.concluirRecebimento(id, t.itens, "PENDENCIA", "Confirmado pela resolução de pendências");
                    enviarMovimentosPendentes();
                    atualizarSaldosDaTransferencia(id, "'TRANSF_ENTRADA','CADASTRO'");
                    local.marcarConcluida(id, "ENTRADA");
                    feito.add("Transferência " + id + ": recebimento confirmado no integrador.");
                } else if (st != null && st.startsWith("RECEBIDA")) {
                    local.marcarConcluida(id, "ENTRADA");
                } else {
                    feito.add("Transferência " + id + ": recebida aqui mas está " + st + " no integrador — CONFERIR.");
                }
            }
        }
        // 2) fichas desta filial em RASCUNHO ha mais de 10 min sem baixa local -> CANCELADA
        for (Transferencia t : integ.paradas("RASCUNHO", "FILIAL_ORIGEM", 10)) {
            if (!local.foiAplicada(t.id, "SAIDA") && integ.trocarStatus(t.id, "RASCUNHO", "CANCELADA", null)) {
                feito.add("Transferência " + t.id + ": envio não concluído, ficha cancelada (estoque não foi baixado).");
            }
        }
        // 3) recebimentos travados em RECEBENDO ha mais de 10 min sem entrada local -> volta a ENVIADA
        for (Transferencia t : integ.paradas("RECEBENDO", "FILIAL_DESTINO", 10)) {
            if (!local.foiAplicada(t.id, "ENTRADA")
                    && integ.trocarStatus(t.id, "RECEBENDO", "ENVIADA", "USUARIO_RECEBIMENTO = NULL, DATA_RECEBIMENTO = NULL")) {
                feito.add("Transferência " + t.id + ": recebimento interrompido, voltou para ENVIADA.");
            }
        }
        int m = enviarMovimentosPendentes();
        if (m > 0) feito.add(m + " movimento(s) enviados para a ficha de movimento.");
        return feito;
    }

    // =====================================================================
    // 1.33.0: INVENTARIO FEITO NO PAINEL DE GESTAO
    // =====================================================================
    /**
     * Chamado a cada ciclo do Agente de Integracao: termina o que ficou pela metade, devolve para
     * FINALIZADO o que travou em APLICANDO sem ser aplicado aqui e aplica os inventarios FINALIZADOS
     * no Painel para esta filial. Retorna as linhas para o log do agente.
     */
    public List<String> sincronizarInventarios() throws Exception {
        ConfigIntegracao.carregar();
        List<String> feito = new ArrayList<>();
        // 1) aplicados aqui e nao confirmados no Painel
        for (Object[] a : local.aplicadasPendentes()) {
            if (!RepositorioFilial.APLICADO_INVENTARIO.equals(a[1])) continue;
            String r = confirmarInventarioAplicado((Integer) a[0]);
            if (r != null) feito.add(r);
        }
        // 2) travados em APLICANDO (outro terminal caiu no meio) sem aplicacao aqui -> volta para FINALIZADO
        for (int id : integ.inventariosParados(10)) {
            if (!local.foiAplicada(id, RepositorioFilial.APLICADO_INVENTARIO) && integ.trocarStatusInventario(id, "APLICANDO", "FINALIZADO"))
                feito.add("Inventário " + id + " do Painel: aplicação interrompida, voltou para a fila.");
        }
        // 3) novos
        for (Modelos.Inventario inv : integ.inventariosPendentes()) {
            if (inv.filial != ConfigIntegracao.FILIAL) continue;
            if (local.foiAplicada(inv.id, RepositorioFilial.APLICADO_INVENTARIO)) {
                if (integ.trocarStatusInventario(inv.id, "FINALIZADO", "APLICANDO")) {
                    String r = confirmarInventarioAplicado(inv.id);
                    if (r != null) feito.add(r);
                }
                continue;
            }
            if (!integ.trocarStatusInventario(inv.id, "FINALIZADO", "APLICANDO")) continue;   // outro terminal pegou
            String usuario = Modelos.corta("PAINEL/" + inv.usuario, 60);
            try {
                local.aplicarInventario(inv, usuario);
            } catch (Exception e) {
                try { integ.trocarStatusInventario(inv.id, "APLICANDO", "FINALIZADO"); } catch (Exception ignorado) { }
                feito.add("ERRO ao aplicar o inventário " + inv.id + " do Painel (estoque NÃO alterado): " + e.getMessage());
                continue;
            }
            int ajustados = 0, semAjuste = 0;
            for (Modelos.ItemInventario it : inv.itens) {
                if (it.saldoPosterior == null) semAjuste++;
                else if (it.saldoPosterior.compareTo(it.saldoAnterior) != 0) ajustados++;
            }
            String resumo = "Inventário " + inv.id + " do Painel (" + inv.descricao + ") aplicado: " + inv.itens.size() + " produto(s), "
                    + ajustados + " com diferença" + (semAjuste > 0 ? ", " + semAjuste + " sem ajuste" : "") + ".";
            try {
                integ.concluirInventario(inv, "");
                try { enviarMovimentosPendentes(); } catch (Exception ignorado) { }
                local.marcarConcluida(inv.id, RepositorioFilial.APLICADO_INVENTARIO);
                feito.add(resumo);
            } catch (Exception e) {
                feito.add(resumo + " O Painel ainda não confirmou (" + e.getMessage() + "): será confirmado no próximo ciclo.");
            }
        }
        return feito;
    }

    /** Inventario ja aplicado aqui: confirma no Painel (se preciso). Retorna a linha para o log ou null. */
    private String confirmarInventarioAplicado(int id) throws Exception {
        Modelos.Inventario inv = integ.carregarInventario(id);
        if ("APLICADO".equals(inv.status)) {
            local.marcarConcluida(id, RepositorioFilial.APLICADO_INVENTARIO);
            return null;
        }
        if ("FINALIZADO".equals(inv.status) && !integ.trocarStatusInventario(id, "FINALIZADO", "APLICANDO")) return null;
        if ("FINALIZADO".equals(inv.status) || "APLICANDO".equals(inv.status)) {
            local.resultadoInventarioAplicado(inv);
            integ.concluirInventario(inv, "Confirmado pela resolução de pendências");
            try { enviarMovimentosPendentes(); } catch (Exception ignorado) { }
            local.marcarConcluida(id, RepositorioFilial.APLICADO_INVENTARIO);
            return "Inventário " + id + " do Painel: aplicação confirmada no Painel.";
        }
        return "Inventário " + id + " do Painel: aplicado aqui mas está " + inv.status + " no Painel — CONFERIR.";
    }

    // =====================================================================
    // FATURAMENTO
    // =====================================================================
    public int sincronizarFaturamento() throws Exception {
        ConfigIntegracao.carregar();
        LocalDate inicio = LocalDate.now().minusDays(ConfigIntegracao.DIAS_FATURAMENTO - 1L);
        RepositorioFilial.ResultadoFaturamento r = local.resumoFaturamento(inicio);
        int dias = 0;
        for (Modelos.FaturamentoDia f : r.dias.values()) if (f.qtdVendas > 0) dias++;
        try {
            integ.gravarFaturamento(r, inicio);
            integ.log("FATURAMENTO", dias, true, "Dias com venda: " + dias + " desde " + inicio
                    + (r.avisos.isEmpty() ? "" : " | " + String.join(" ", r.avisos)));
        } catch (Exception e) {
            integ.log("FATURAMENTO", dias, false, e.getMessage());
            throw e;
        }
        return dias;
    }

    // =====================================================================
    // 1.8.0: VENDAS, ATIVACAO E ATUALIZACOES DE CADASTRO
    // =====================================================================
    /** Vendas (com itens, preco de tabela x praticado e nota) dos ultimos DIAS_FATURAMENTO dias. */
    public int sincronizarVendas() throws Exception {
        ConfigIntegracao.carregar();
        LocalDate inicio = LocalDate.now().minusDays(ConfigIntegracao.DIAS_FATURAMENTO - 1L);
        List<Map<String, Object>> vendas = local.lerVendas(inicio);
        try {
            int n = integ.gravarVendas(inicio, vendas);
            integ.log("VENDAS", n, true, "Vendas enviadas desde " + inicio);
            return n;
        } catch (Exception e) {
            integ.log("VENDAS", vendas.size(), false, e.getMessage());
            throw e;
        }
    }

    /** CNPJ e nome do cadastro da empresa deste banco ({cnpj, nome}, ou null). */
    public String[] empresa() {
        try { return local.dadosEmpresa(); } catch (Exception e) { return null; }
    }

    /** MATRIZ: ativa na nuvem com o codigo da Aplica Digital; a senha vira a do usuario admin do aplicativo. */
    public String ativarMatriz(String cnpj, String codigo, String senha, String nomeLoja) throws Exception {
        Map<String, Object> r = integ.ativarMatriz(cnpj, codigo, senha);
        ConfigIntegracao.CNPJ_CLIENTE = JsonInt.str(r, "cnpj", cnpj).replaceAll("\\D", "");
        ConfigIntegracao.CHAVE_FILIAL = JsonInt.str(r, "chave", "");
        definirFilial(1, nomeLoja == null || nomeLoja.trim().isEmpty() ? "MATRIZ" : nomeLoja.trim().toUpperCase());
        return JsonInt.str(r, "cliente", "");
    }

    /**
     * 1.16.0: gera / mostra a chave desta loja pelo CNPJ da matriz (sem codigo da Aplica Digital) e ja grava a configuracao.
     * Devolve {cliente, chaveFormatada, novo, descricao}.
     */
    public Map<String, Object> chavePorCnpj(String cnpj, int filial, String nomeLoja, String senha) throws Exception {
        String[] emp = empresa();
        String razao = emp != null && emp.length > 1 && filial == 1 ? emp[1] : "";
        Map<String, Object> r = integ.chavePorCnpj(cnpj, filial, nomeLoja == null ? "" : nomeLoja.trim().toUpperCase(), razao, senha);
        ConfigIntegracao.CNPJ_CLIENTE = JsonInt.str(r, "cnpj", cnpj).replaceAll("\\D", "");
        ConfigIntegracao.CHAVE_FILIAL = JsonInt.str(r, "chave", "");
        int f = JsonInt.inteiro(r, "filial", filial);
        definirFilial(f, JsonInt.str(r, "nome", f == 1 ? "MATRIZ" : "FILIAL " + f));
        String desc = JsonInt.str(r, "cliente", "") + " - loja " + f + " (" + ConfigIntegracao.FILIAL_NOME + ")";
        if (f != 1) {
            try {
                int[] u = receberUsuarios();
                desc += "\nUsuários da matriz: " + u[0] + " cadastrado(s), " + u[1] + " atualizado(s).";
            } catch (Exception e) {
                desc += "\nUsuários da matriz: ainda não recebidos (" + e.getMessage() + ").";
            }
        }
        r.put("descricao", desc);
        return r;
    }

    /** FILIAL: conecta com o codigo gerado na matriz (recebe o CNPJ do cliente, o numero e a chave desta loja). */
    public String conectarFilial(String codigo, String nomeLoja) throws Exception {
        Map<String, Object> r = integ.conectarFilial(codigo);
        ConfigIntegracao.CNPJ_CLIENTE = JsonInt.str(r, "cnpj", "").replaceAll("\\D", "");
        ConfigIntegracao.CHAVE_FILIAL = JsonInt.str(r, "chave", "");
        int filial = JsonInt.inteiro(r, "filial", 2);
        definirFilial(filial, nomeLoja == null || nomeLoja.trim().isEmpty() ? "FILIAL " + filial : nomeLoja.trim().toUpperCase());
        return JsonInt.str(r, "cliente", "") + " - filial " + filial;
    }

    /**
     * FILIAL (1.9.0): CNPJ da matriz (ou desta filial, se foi cadastrado na matriz) + chave gerada na matriz
     * ("XXXX-XXXX-XXXX-XXXX/2"). Grava a configuracao e ja traz os usuarios da matriz. Retorna a descricao.
     */
    public String conectarComChave(String cnpj, String chave, String nomeLoja) throws Exception {
        Map<String, Object> r = integ.conectarComChave(cnpj, chave);
        ConfigIntegracao.CNPJ_CLIENTE = JsonInt.str(r, "cnpj", "").replaceAll("\\D", "");
        ConfigIntegracao.CHAVE_FILIAL = JsonInt.str(r, "chave", "");
        int filial = JsonInt.inteiro(r, "filial", 2);
        String nome = nomeLoja == null || nomeLoja.trim().isEmpty() ? JsonInt.str(r, "nome", "FILIAL " + filial) : nomeLoja.trim().toUpperCase();
        definirFilial(filial, nome);
        String desc = JsonInt.str(r, "cliente", "") + " - filial " + filial + " (" + nome + ")";
        try {
            int[] u = receberUsuarios();
            desc += "\nUsuários da matriz: " + u[0] + " cadastrado(s), " + u[1] + " atualizado(s).";
        } catch (Exception e) {
            desc += "\nUsuários da matriz: ainda não recebidos (" + e.getMessage() + ").";
        }
        return desc;
    }

    /** MATRIZ: envia os usuarios do sistema para a nuvem (as filiais recebem). */
    public int enviarUsuarios() throws Exception {
        if (ConfigIntegracao.FILIAL != 1) return 0;
        return integ.enviarUsuarios(local.usuariosParaEnviar());
    }

    /** FILIAL: cadastra/atualiza aqui os usuarios que a matriz enviou. Retorna {novos, atualizados}. */
    public int[] receberUsuarios() throws Exception {
        if (ConfigIntegracao.FILIAL == 1) return new int[]{0, 0};
        String[] emp = empresa();
        int[] r = local.aplicarUsuarios(integ.listarUsuarios(), emp == null ? "" : emp[0], ConfigIntegracao.FILIAL);
        if (r[0] + r[1] > 0) integ.log("USUARIOS", r[0] + r[1], true, "Usuários da matriz: " + r[0] + " novo(s), " + r[1] + " atualizado(s)");
        return r;
    }

    /**
     * 1.17.0: clientes nos dois sentidos (matriz <-> filiais), por CPF/CNPJ; vale a alteracao mais recente.
     * Nunca lanca erro: devolve as linhas para o relatorio (servidor antigo = aviso de que precisa do IntegraNuvem 1.7.0).
     */
    public List<String> sincronizarClientes() {
        try {
            ConfigIntegracao.carregar();
            return ClientesIntegracao.sincronizar(this);
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            List<String> l = new ArrayList<>();
            l.add(m.contains("desconhecida") ? "Clientes: o servidor da nuvem ainda nao tem a integracao de clientes (precisa do IntegraNuvem 1.7.0)."
                    : "ERRO nos clientes: " + m.replace('\n', ' '));
            return l;
        }
    }

    /** Usuarios: a matriz envia, a filial recebe. Uma linha para o relatorio. */
    public String sincronizarUsuarios() throws Exception {
        if (ConfigIntegracao.FILIAL == 1) return "Usuários enviados para as filiais: " + enviarUsuarios() + ".";
        int[] u = receberUsuarios();
        return "Usuários recebidos da matriz: " + u[0] + " novo(s), " + u[1] + " atualizado(s).";
    }

    /** Atualizacoes de cadastro que as outras lojas enviaram e que ainda nao entraram aqui. */
    public static class Atualizacoes {
        public final List<RepositorioFilial.AtualizacaoProduto> lista = new ArrayList<>();
        public String agora;
        /** Linha do relatorio dos usuarios recebidos da matriz (so na filial). */
        public String usuarios;
    }

    public Atualizacoes buscarAtualizacoes() throws Exception {
        return buscarAtualizacoes("ULTIMA_ATUALIZACAO_RECEBIDA", null);
    }

    /**
     * @param chaveDesde config com "ate quando ja foi recebido"
     * @param soDaFilial so as alteracoes que vieram desta filial (1 = matriz); null = de todas as lojas
     */
    public Atualizacoes buscarAtualizacoes(String chaveDesde, Integer soDaFilial) throws Exception {
        ConfigIntegracao.carregar();
        String desde = local.config(chaveDesde);
        Map<String, Object> r = integ.atualizacoesDeProdutos(desde);
        List<Modelos.ProdutoIntegrado> nuvem = new ArrayList<>();
        Map<String, String> origens = new java.util.HashMap<>();
        for (Map<String, Object> m : JsonInt.objetos(r.get("produtos"))) {
            Modelos.ProdutoIntegrado p = new Modelos.ProdutoIntegrado();
            p.chave = JsonInt.str(m, "chave", "");
            p.codigoProduto = JsonInt.str(m, "codigo", "");
            p.ean = JsonInt.str(m, "ean", "");
            p.descricao = JsonInt.str(m, "descricao", "");
            p.unidade = JsonInt.str(m, "unidade", "");
            p.ncm = JsonInt.str(m, "ncm", "");
            p.cfop = JsonInt.str(m, "cfop", "");
            p.grupo = JsonInt.str(m, "grupo", "");
            p.preco = Modelos.nz(JsonInt.dec(m, "preco"));
            p.custo = Modelos.nz(JsonInt.dec(m, "custo"));
            if (m.containsKey("ativo") && m.get("ativo") != null) {   // 1.9.7 (servidor 1.2.1+)
                Object at = m.get("ativo");
                p.ativo = Boolean.TRUE.equals(at) || "1".equals(String.valueOf(at)) || "true".equalsIgnoreCase(String.valueOf(at));
            }
            if (p.chave.isEmpty()) continue;
            if (soDaFilial != null && !String.valueOf(soDaFilial).equals(JsonInt.str(m, "filialOrigem", "").trim())) continue;
            nuvem.add(p);
            String nome = JsonInt.str(m, "nomeOrigem", "");
            origens.put(p.chave, nome.isEmpty() ? "filial " + JsonInt.str(m, "filialOrigem", "") : nome);
        }
        Atualizacoes a = new Atualizacoes();
        a.agora = JsonInt.str(r, "agora", null);
        a.lista.addAll(local.compararCadastro(nuvem, origens));
        return a;
    }

    /** Aplica as marcadas (estoque desta loja nao muda) e guarda ate quando ja foi recebido. Retorna {alterados, novos}. */
    public int[] aplicarAtualizacoes(Atualizacoes a) throws Exception {
        int[] r = local.aplicarAtualizacoes(a.lista);
        if (a.agora != null) local.gravarConfig("ULTIMA_ATUALIZACAO_RECEBIDA", a.agora);
        integ.log("ATUALIZACOES", r[0] + r[1], true, "Cadastro recebido: " + r[0] + " alterado(s), " + r[1] + " novo(s)");
        return r;
    }

    /**
     * 1.10.1 - FILIAL: recebe SOZINHA (agente e ao fechar o sistema) o cadastro de produtos atualizado pela MATRIZ:
     * descricao, unidade, preco, ativo, EAN, NCM, grupo, custo e produtos novos (com estoque zero).
     * O ESTOQUE desta loja nunca muda (matriz e filial tem estoques separados) e o CFOP de cada loja fica como esta.
     * Na matriz nao faz nada (ela e a origem). Retorna a linha do relatorio, ou null na matriz.
     */
    public String receberCadastroDaMatriz() throws Exception {
        ConfigIntegracao.carregar();
        if (ConfigIntegracao.FILIAL == 1) return null;
        Atualizacoes a = buscarAtualizacoes("ULTIMA_ATUALIZACAO_AUTO_MATRIZ", 1);
        int[] r = a.lista.isEmpty() ? new int[]{0, 0} : local.aplicarAtualizacoes(a.lista);
        if (a.agora != null) local.gravarConfig("ULTIMA_ATUALIZACAO_AUTO_MATRIZ", a.agora);
        if (r[0] + r[1] > 0) integ.log("ATUALIZACOES", r[0] + r[1], true, "Automático da matriz: " + r[0] + " alterado(s), " + r[1] + " novo(s)");
        return "Cadastro recebido da matriz: " + r[0] + " produto(s) alterado(s), " + r[1] + " novo(s) (estoque desta loja não muda).";
    }

    /** Tudo: pendencias, produtos/estoque e faturamento. Retorna o relatorio. */
    public List<String> sincronizarTudo() {
        List<String> rel = new ArrayList<>();
        try {
            rel.addAll(resolverPendencias());
        } catch (Exception e) {
            rel.add("ERRO nas pendências: " + e.getMessage());
        }
        try {
            String r = receberCadastroDaMatriz(); // 1.10.1: filial recebe antes de enviar
            if (r != null) rel.add(r);
        } catch (Exception e) {
            rel.add("ERRO ao receber o cadastro da matriz: " + e.getMessage());
        }
        try {
            rel.add("Produtos/estoque enviados: " + sincronizarProdutos());
        } catch (Exception e) {
            rel.add("ERRO produtos/estoque: " + e.getMessage());
        }
        try {
            rel.add("Faturamento enviado: " + sincronizarFaturamento() + " dia(s) com venda nos últimos "
                    + ConfigIntegracao.DIAS_FATURAMENTO + " dias.");
        } catch (Exception e) {
            rel.add("ERRO faturamento: " + e.getMessage());
        }
        try {
            rel.add("Vendas enviadas (com itens e nota): " + sincronizarVendas());
        } catch (Exception e) {
            rel.add("ERRO vendas: " + e.getMessage());
        }
        try {
            rel.add(sincronizarUsuarios());
        } catch (Exception e) {
            rel.add("ERRO usuários: " + e.getMessage());
        }
        List<String> cli = sincronizarClientes();
        if (cli.isEmpty()) rel.add("Clientes: nada novo para enviar ou receber.");
        rel.addAll(cli);
        String emp = EmpresaIntegracao.sincronizar(this);
        if (emp != null) rel.add(emp);
        String equip = EquipamentosIntegracao.sincronizar(this);
        if (equip != null) rel.add(equip);
        String cred = CrediarioIntegracao.sincronizar(this);   // 1.37.0: compras em aberto do crediario
        if (cred != null) rel.add(cred);
        return rel;
    }
}
