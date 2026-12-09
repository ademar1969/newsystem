package faturamento;

import fiscal.ConfigFiscal;
import fiscal.DestinatarioNfe;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Verificar Erros": confere cliente (CPF/CNPJ, IE, endereco), itens (valor, NCM, cadastro),
 * pedidos, configuracao fiscal e, quando informados, os dados da nota (CFOP, parcelas, transportadora).
 */
public class ValidadorFaturamento {

    public static List<Pendencia> validar(List<PedidoFat> pedidos, List<ItemFat> itens, DestinatarioNfe dest,
                                          String erroDestinatario, DadosNotaFat dados) {
        List<Pendencia> p = new ArrayList<>();

        // ---------------- Pedidos ----------------
        if (pedidos.isEmpty()) {
            p.add(new Pendencia(Pendencia.Tipo.PEDIDO, true, 0, "", "Nenhum pedido selecionado para faturar."));
            return p;
        }
        Set<Integer> clientes = new HashSet<>();
        for (PedidoFat ped : pedidos) {
            clientes.add(ped.idCliente);
            if (ped.bloqueado) {
                p.add(new Pendencia(Pendencia.Tipo.PEDIDO, true, 0, "Pedido " + ped.idVenda,
                        "Pedido já possui documento: " + ped.documento));
            }
            BigDecimal somaItens = BigDecimal.ZERO;
            int qtd = 0;
            for (ItemFat it : itens) {
                if (it.idVenda == ped.idVenda) { somaItens = somaItens.add(it.valorTotal); qtd++; }
            }
            BigDecimal servicos = nfse.NfseRepository.valorServicosDaVenda(ped.idVenda);   // 1.13.0: vao na NFS-e
            if (qtd == 0) {
                p.add(new Pendencia(Pendencia.Tipo.PEDIDO, true, 0, "Pedido " + ped.idVenda, servicos.signum() > 0
                        ? "Pedido só com SERVIÇOS: emita a NFS-e (Pedidos Finalizados > NFS-e)." : "Pedido sem itens (itens_venda vazio)."));
            } else if (somaItens.subtract(ped.valorTotal.subtract(servicos)).abs().compareTo(new BigDecimal("0.01")) > 0) {
                p.add(new Pendencia(Pendencia.Tipo.PEDIDO, false, 0, "Pedido " + ped.idVenda,
                        String.format("Soma dos itens (R$ %,.2f) diferente do total do pedido (R$ %,.2f). A nota sairá com a soma dos itens.",
                                somaItens, ped.valorTotal)));
            }
        }
        if (clientes.size() > 1) {
            p.add(new Pendencia(Pendencia.Tipo.PEDIDO, true, 0, "",
                    "Os pedidos selecionados são de clientes diferentes. Uma NF-e só pode ter um destinatário."));
        }
        if (clientes.contains(0)) {
            p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, 0, "",
                    "Pedido sem cliente (consumidor/balcão). Para NF-e o cliente precisa estar cadastrado."));
        }

        // ---------------- Cliente ----------------
        int idCli = pedidos.get(0).idCliente;
        String refCli = idCli + " - " + pedidos.get(0).nomeCliente;
        if (dest == null) {
            p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli,
                    "Não foi possível ler o cadastro do cliente" + (erroDestinatario == null ? "." : ": " + erroDestinatario)));
        } else {
            String doc = dest.cpfCnpj == null ? "" : dest.cpfCnpj.replaceAll("[^0-9]", "");
            if (doc.isEmpty()) {
                p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "CPF/CNPJ não informado."));
            } else if (doc.length() == 11) {
                if (!cpfValido(doc)) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "CPF inválido: " + doc));
            } else if (doc.length() == 14) {
                if (!cnpjValido(doc)) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "CNPJ inválido: " + doc));
                String ie = dest.ie == null ? "" : dest.ie.trim();
                String ieNum = ie.replaceAll("[^0-9]", "");
                if (ie.isEmpty()) {
                    p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli,
                            "Inscrição Estadual não informada (cliente com CNPJ). Informe o número ou ISENTO."));
                } else if (!"ISENTO".equalsIgnoreCase(ie) && ieNum.length() < 2) {
                    p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Inscrição Estadual inválida: " + ie));
                } else if ("SP".equalsIgnoreCase(dest.uf.trim()) && !"ISENTO".equalsIgnoreCase(ie) && ieNum.length() != 12) {
                    p.add(new Pendencia(Pendencia.Tipo.CLIENTE, false, idCli, refCli,
                            "Inscrição Estadual de SP normalmente tem 12 números (informado: " + ie + ")."));
                }
            } else {
                p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "CPF/CNPJ com quantidade de números inválida: " + doc));
            }
            if (dest.nome.trim().length() < 2) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Nome / Razão social não informado."));
            if (dest.logradouro.trim().isEmpty()) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Endereço não informado."));
            if (dest.numero.trim().isEmpty()) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, false, idCli, refCli, "Número do endereço não informado (sairá S/N)."));
            if (dest.bairro.trim().isEmpty()) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Bairro não informado."));
            if (dest.municipio.trim().isEmpty()) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Cidade não informada."));
            else if (!fiscal.CodigoMunicipio.valido(dest.codigoMunicipio)) {
                p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli,
                        "Código IBGE da cidade não encontrado (" + dest.municipio.trim() + "/" + dest.uf.trim() + "). "
                                + "Clique em Corrigir e use \"Buscar pelo CEP\" (precisa de internet) ou digite o código de 7 números."));
            }
            if (!dest.uf.trim().matches("[A-Za-z]{2}")) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "Estado (UF) inválido: '" + dest.uf + "'."));
            if (dest.cep.replaceAll("[^0-9]", "").length() != 8) p.add(new Pendencia(Pendencia.Tipo.CLIENTE, true, idCli, refCli, "CEP deve ter 8 números (informado: '" + dest.cep + "')."));
        }

        // ---------------- Itens ----------------
        Set<String> produtosAvisados = new HashSet<>();
        for (ItemFat it : itens) {
            String ref = it.codigoProduto + " - " + it.descricao;
            String chave = it.idProduto + "|" + it.codigoProduto;
            boolean primeiraVez = produtosAvisados.add(chave);
            if (!it.produtoCadastrado) {
                if (primeiraVez) p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, 0, ref,
                        "Produto não encontrado no cadastro de produtos (pedido " + it.idVenda + ")."));
                continue;
            }
            if (primeiraVez && !fiscal.EmissorNfceService.ncmValido(it.ncm)) {
                p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, ref,
                        it.ncm.isEmpty() ? "Produto sem NCM." : "NCM inválido: '" + it.ncm + "' (precisa de 8 números)."));
            }
            if (primeiraVez && it.descricao.trim().length() < 2) {
                p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, ref, "Produto sem descrição."));
            }
            if (it.quantidade == null || it.quantidade.signum() <= 0) {
                p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, ref, "Quantidade zerada no pedido " + it.idVenda + "."));
            }
            if (it.valorUnitario == null || it.valorUnitario.signum() <= 0) {
                p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, ref, "Valor unitário zerado no pedido " + it.idVenda + "."));
            }
            if (it.valorTotal == null || it.valorTotal.signum() <= 0) {
                p.add(new Pendencia(Pendencia.Tipo.PRODUTO, true, it.idProduto, ref, "Valor total zerado no pedido " + it.idVenda + "."));
            } else if (it.quantidade != null && it.valorUnitario != null) {
                BigDecimal calc = it.quantidade.multiply(it.valorUnitario);
                if (calc.subtract(it.valorTotal).abs().compareTo(new BigDecimal("0.02")) > 0) {
                    p.add(new Pendencia(Pendencia.Tipo.PRODUTO, false, it.idProduto, ref,
                            String.format("Qtd x unitário (R$ %,.2f) diferente do total do item (R$ %,.2f) no pedido %d. "
                                    + "O unitário será recalculado.", calc, it.valorTotal, it.idVenda)));
                }
            }
        }

        // ---------------- Configuracao fiscal ----------------
        try {
            ConfigFiscal.carregar();
            try {
                int prox = new fiscal.NfceRepository().proximoNumeroPrevisto("55", ConfigFiscal.SERIE_NFE);
                if (prox <= 0) {
                    p.add(new Pendencia(Pendencia.Tipo.CONFIGURACAO, true, 0, "Numeração NF-e",
                            "Numeração da NF-e (modelo 55, série " + ConfigFiscal.SERIE_NFE + ") não cadastrada. No MySQL: "
                                    + "INSERT INTO controle_numeracao VALUES ('55', " + ConfigFiscal.SERIE_NFE + ", <último número emitido>);"));
                }
            } catch (Exception e) {
                p.add(new Pendencia(Pendencia.Tipo.CONFIGURACAO, true, 0, "Numeração NF-e",
                        "Não foi possível ler a numeração da NF-e: " + e.getMessage()));
            }
        } catch (Exception e) {
            p.add(new Pendencia(Pendencia.Tipo.CONFIGURACAO, true, 0, ConfigFiscal.ARQUIVO, e.getMessage()));
        }

        // ---------------- Dados da nota ----------------
        if (dados != null) validarDadosNota(p, dados, dest, itens);
        return p;
    }

    static void validarDadosNota(List<Pendencia> p, DadosNotaFat d, DestinatarioNfe dest, List<ItemFat> itens) {
        String cfop = d.cfop == null ? "" : d.cfop.replaceAll("[^0-9]", "");
        if (cfop.length() != 4) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "CFOP", "CFOP deve ter 4 números."));
        } else if (dest != null && dest.uf.trim().length() == 2) {
            boolean fora = !dest.uf.trim().equalsIgnoreCase(ConfigFiscal.UF);
            if (fora && cfop.startsWith("5")) p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "CFOP " + cfop,
                    "Cliente de outro estado (" + dest.uf + "): use CFOP interestadual (6xxx)."));
            if (!fora && cfop.startsWith("6")) p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "CFOP " + cfop,
                    "Cliente do mesmo estado (" + dest.uf + "): use CFOP estadual (5xxx)."));
        }
        if (("5405".equals(cfop) || "6404".equals(cfop)) && ConfigFiscal.CEST_PADRAO.length() != 7) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "CFOP " + cfop, "CFOP com substituição tributária exige CEST no emitente.properties."));
        }
        if (d.naturezaOperacao == null || d.naturezaOperacao.trim().length() < 3) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Natureza", "Informe a natureza da operação."));
        }
        BigDecimal total = BigDecimal.ZERO;
        for (ItemFat it : itens) total = total.add(it.valorTotal);
        if (d.indicadorPagamento == 1 && !d.parcelas.isEmpty()
                && d.totalParcelas().subtract(total).abs().compareTo(new BigDecimal("0.01")) > 0) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Parcelas",
                    String.format("Soma das parcelas (R$ %,.2f) diferente do total da nota (R$ %,.2f).", d.totalParcelas(), total)));
        }
        for (DadosNotaFat.Parcela pa : d.parcelas) {
            if (pa.vencimento == null || pa.valor == null || pa.valor.signum() <= 0) {
                p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Parcelas", "Parcela sem vencimento ou com valor zerado."));
                break;
            }
        }
        if (d.modalidadeFrete != 9 && d.temTransportadora()) {
            String doc = d.transpCnpjCpf.replaceAll("[^0-9]", "");
            if (!doc.isEmpty() && !(doc.length() == 14 ? cnpjValido(doc) : doc.length() == 11 && cpfValido(doc))) {
                p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Transportadora", "CNPJ/CPF da transportadora inválido."));
            }
            if (!d.transpUf.trim().isEmpty() && !d.transpUf.trim().matches("[A-Za-z]{2}")) {
                p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Transportadora", "UF da transportadora inválida."));
            }
        }
        if ((d.modalidadeFrete == 0 || d.modalidadeFrete == 1 || d.modalidadeFrete == 2) && !d.temTransportadora()) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, false, 0, "Transportadora",
                    "Frete por conta de emitente/destinatário/terceiros sem transportadora informada."));
        }
        if (!d.veiculoPlaca.trim().isEmpty() && !d.veiculoPlaca.trim().toUpperCase().replaceAll("[^A-Z0-9]", "").matches("[A-Z]{3}[0-9][A-Z0-9][0-9]{2}")) {
            p.add(new Pendencia(Pendencia.Tipo.NOTA, true, 0, "Veículo", "Placa do veículo inválida."));
        }
    }

    public static boolean temErro(List<Pendencia> lista) {
        for (Pendencia p : lista) if (p.erro) return true;
        return false;
    }

    // ---------------- CPF / CNPJ ----------------
    public static boolean cpfValido(String cpf) {
        if (cpf == null || !cpf.matches("\\d{11}") || cpf.chars().distinct().count() == 1) return false;
        int s = 0;
        for (int i = 0; i < 9; i++) s += (cpf.charAt(i) - '0') * (10 - i);
        int d1 = 11 - s % 11; if (d1 >= 10) d1 = 0;
        s = 0;
        for (int i = 0; i < 10; i++) s += (cpf.charAt(i) - '0') * (11 - i);
        int d2 = 11 - s % 11; if (d2 >= 10) d2 = 0;
        return d1 == cpf.charAt(9) - '0' && d2 == cpf.charAt(10) - '0';
    }

    public static boolean cnpjValido(String cnpj) {
        if (cnpj == null || !cnpj.matches("\\d{14}") || cnpj.chars().distinct().count() == 1) return false;
        int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int s = 0;
        for (int i = 0; i < 12; i++) s += (cnpj.charAt(i) - '0') * p1[i];
        int d1 = s % 11 < 2 ? 0 : 11 - s % 11;
        s = 0;
        for (int i = 0; i < 13; i++) s += (cnpj.charAt(i) - '0') * p2[i];
        int d2 = s % 11 < 2 ? 0 : 11 - s % 11;
        return d1 == cnpj.charAt(12) - '0' && d2 == cnpj.charAt(13) - '0';
    }
}
