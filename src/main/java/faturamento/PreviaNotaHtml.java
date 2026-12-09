package faturamento;

import fiscal.ConfigFiscal;
import fiscal.DestinatarioNfe;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Espelho da nota (HTML simples para JEditorPane): mostra como a NF-e vai sair, com a tarja
 * "PRE-VISUALIZACAO - SEM VALOR FISCAL" e a lista de erros/avisos no topo. Nao consome numero.
 */
public class PreviaNotaHtml {

    private static final DecimalFormat MOEDA = new DecimalFormat("#,##0.00", UiFat.BR);
    private static final DecimalFormat QTD = new DecimalFormat("#,##0.####", UiFat.BR);
    private static final DecimalFormat UNIT = new DecimalFormat("#,##0.00##", UiFat.BR);
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public static String gerar(int numeroPrevisto, DestinatarioNfe d, List<ItemFat> itensNota, DadosNotaFat dados,
                               List<Long> pedidos, List<Pendencia> pendencias) {
        StringBuilder h = new StringBuilder(8192);
        h.append("<html><body style='font-family:Arial; font-size:10px; margin:6px'>");
        h.append("<table width='100%' cellpadding='6' cellspacing='0' bgcolor='#FFF4CC' border='1'><tr><td align='center'>")
                .append("<font size='5' color='#B00000'><b>PRÉ-VISUALIZAÇÃO — SEM VALOR FISCAL</b></font><br>")
                .append("Espelho da NF-e para conferência. A nota definitiva só existe após a autorização da SEFAZ.")
                .append("</td></tr></table><br>");

        // Erros / avisos
        if (pendencias != null && !pendencias.isEmpty()) {
            int erros = 0;
            for (Pendencia p : pendencias) if (p.erro) erros++;
            h.append("<table width='100%' cellpadding='3' cellspacing='0' border='1' bgcolor='")
                    .append(erros > 0 ? "#FDE2E2" : "#FFF8E1").append("'>");
            h.append("<tr><td colspan='3'><b>").append(erros > 0 ? erros + " ERRO(S) — a nota NÃO pode ser emitida ainda" : "Somente avisos")
                    .append("</b></td></tr>");
            for (Pendencia p : pendencias) {
                h.append("<tr><td width='70'>").append(p.erro ? "<font color='#B00000'><b>ERRO</b></font>" : "<font color='#8A6D00'>AVISO</font>")
                        .append("</td><td width='180'>").append(esc(p.tipo.descricao + (p.referencia.isEmpty() ? "" : ": " + p.referencia)))
                        .append("</td><td>").append(esc(p.mensagem)).append("</td></tr>");
            }
            h.append("</table><br>");
        } else {
            h.append("<table width='100%' cellpadding='3' border='1' bgcolor='#E3F6E8'><tr><td><b>Nenhum erro encontrado.</b></td></tr></table><br>");
        }

        // Emitente / numero
        String cfop = dados.cfop;
        h.append("<table width='100%' cellpadding='4' cellspacing='0' border='1'><tr>");
        h.append("<td width='60%'><b>").append(esc(ConfigFiscal.NOME_EMITENTE)).append("</b><br>")
                .append(esc(ConfigFiscal.ENDERECO)).append(", ").append(esc(ConfigFiscal.NRO)).append(" - ").append(esc(ConfigFiscal.BAIRRO))
                .append("<br>").append(esc(ConfigFiscal.MUNICIPIO)).append(" / ").append(esc(ConfigFiscal.UF))
                .append(" - CEP ").append(esc(ConfigFiscal.CEP))
                .append("<br>CNPJ ").append(esc(fmtDoc(ConfigFiscal.CNPJ_EMITENTE))).append(" &nbsp; IE ").append(esc(ConfigFiscal.IE_EMITENTE))
                .append("</td>");
        h.append("<td align='center'><font size='4'><b>DANFE</b></font><br>1 - SAÍDA<br><b>Nº ")
                .append(numeroPrevisto > 0 ? String.format("%09d", numeroPrevisto).replaceAll("(\\d{3})(\\d{3})(\\d{3})", "$1.$2.$3") + " (previsto)" : "(sem numeração)")
                .append("</b><br>SÉRIE ").append(ConfigFiscal.SERIE_NFE)
                .append("<br>Ambiente: ").append("1".equals(ConfigFiscal.AMBIENTE.trim()) ? "PRODUÇÃO" : "<font color='#B00000'>HOMOLOGAÇÃO</font>")
                .append("</td></tr>");
        h.append("<tr><td colspan='2'>NATUREZA DA OPERAÇÃO: <b>").append(esc(dados.naturezaOperacao.toUpperCase()))
                .append("</b> &nbsp;&nbsp; CFOP: <b>").append(esc(cfop)).append("</b> &nbsp;&nbsp; Consumidor final: ")
                .append(dados.consumidorFinal ? "SIM" : "NÃO").append("</td></tr></table><br>");

        // Destinatario
        h.append(titulo("DESTINATÁRIO / REMETENTE"));
        h.append("<table width='100%' cellpadding='3' cellspacing='0' border='1'>");
        if (d == null) {
            h.append("<tr><td><font color='#B00000'>Cadastro do cliente não carregado.</font></td></tr>");
        } else {
            h.append("<tr><td colspan='2'>NOME / RAZÃO SOCIAL<br><b>").append(esc(d.nome)).append("</b></td>")
                    .append("<td>CNPJ / CPF<br><b>").append(esc(fmtDoc(d.cpfCnpj))).append("</b></td>")
                    .append("<td>INSCRIÇÃO ESTADUAL<br><b>").append(esc(d.cpfCnpj.length() == 14 ? d.ie : "")).append("</b></td></tr>");
            h.append("<tr><td colspan='2'>ENDEREÇO<br><b>").append(esc(d.logradouro)).append(", ")
                    .append(esc(d.numero.isEmpty() ? "S/N" : d.numero)).append(d.complemento.isEmpty() ? "" : " - " + esc(d.complemento))
                    .append("</b></td><td>BAIRRO<br><b>").append(esc(d.bairro)).append("</b></td>")
                    .append("<td>CEP<br><b>").append(esc(d.cep)).append("</b></td></tr>");
            h.append("<tr><td colspan='2'>MUNICÍPIO<br><b>").append(esc(d.municipio)).append("</b></td><td>UF<br><b>")
                    .append(esc(d.uf)).append("</b></td><td>FONE / E-MAIL<br><b>").append(esc(d.telefone)).append(" ")
                    .append(esc(d.email)).append("</b></td></tr>");
        }
        h.append("</table><br>");

        // Fatura
        BigDecimal total = NfeFaturamentoNotaBuilder.total(itensNota);
        h.append(titulo("FATURA / CONDIÇÃO: " + dados.descricaoCondicao + (dados.indicadorPagamento == 1 ? " (A PRAZO)" : " (À VISTA)")));
        if (dados.indicadorPagamento == 1 && !dados.parcelas.isEmpty()) {
            h.append("<table cellpadding='3' cellspacing='0' border='1'><tr>");
            int i = 1;
            for (DadosNotaFat.Parcela p : dados.parcelas) {
                h.append("<td>").append(String.format("%03d", i++)).append("<br>").append(p.vencimento == null ? "" : p.vencimento.format(DATA))
                        .append("<br><b>R$ ").append(MOEDA.format(p.valor)).append("</b></td>");
            }
            h.append("</tr></table><br>");
        } else {
            h.append("<br>");
        }

        // Itens
        h.append(titulo("DADOS DOS PRODUTOS"));
        h.append("<table width='100%' cellpadding='2' cellspacing='0' border='1'><tr bgcolor='#EEEEEE'>")
                .append("<td><b>CÓDIGO</b></td><td><b>DESCRIÇÃO</b></td><td><b>NCM</b></td><td><b>CFOP</b></td><td><b>UN</b></td>")
                .append("<td align='right'><b>QTD</b></td><td align='right'><b>V. UNIT</b></td><td align='right'><b>V. TOTAL</b></td></tr>");
        for (ItemFat it : itensNota) {
            boolean ncmOk = fiscal.EmissorNfceService.ncmValido(it.ncm);
            h.append("<tr><td>").append(esc(it.codigoNota())).append("</td><td>")
                    .append(esc(it.descricao)).append(it.idVenda > 0 ? " <font color='#666666'>(ped. " + it.idVenda + ")</font>" : "")
                    .append(it.observacao == null || it.observacao.trim().isEmpty() ? ""
                            : " <font color='#B05000'><b>[" + esc(it.observacao.trim().toUpperCase()) + "]</b></font>")
                    .append("</td><td>").append(ncmOk ? esc(it.ncm) : "<font color='#B00000'><b>" + (it.ncm.isEmpty() ? "SEM NCM" : esc(it.ncm)) + "</b></font>")
                    .append("</td><td>").append(esc(cfop)).append("</td><td>").append(esc(it.unidade))
                    .append("</td><td align='right'>").append(QTD.format(it.quantidade))
                    .append("</td><td align='right'>").append(it.valorUnitario.signum() > 0 ? UNIT.format(it.valorUnitario) : "<font color='#B00000'><b>0,00</b></font>")
                    .append("</td><td align='right'>").append(MOEDA.format(it.valorTotal)).append("</td></tr>");
        }
        h.append("</table><br>");

        // Totais
        h.append(titulo("CÁLCULO DO IMPOSTO"));
        h.append("<table width='100%' cellpadding='3' cellspacing='0' border='1'><tr>")
                .append("<td>VALOR TOTAL DOS PRODUTOS<br><b>R$ ").append(MOEDA.format(total)).append("</b></td>")
                .append("<td>VALOR DO FRETE<br><b>0,00</b></td><td>DESCONTO<br><b>0,00</b></td>")
                .append("<td bgcolor='#EEEEEE'>VALOR TOTAL DA NOTA<br><font size='4'><b>R$ ").append(MOEDA.format(total)).append("</b></font></td>")
                .append("</tr></table><br>");

        // Transporte
        h.append(titulo("TRANSPORTADOR / VOLUMES TRANSPORTADOS"));
        h.append("<table width='100%' cellpadding='3' cellspacing='0' border='1'><tr>")
                .append("<td colspan='2'>RAZÃO SOCIAL<br><b>").append(esc(dados.transpNome)).append("</b></td>")
                .append("<td>FRETE POR CONTA<br><b>").append(esc(DialogoDadosNota.descricaoFrete(dados.modalidadeFrete))).append("</b></td>")
                .append("<td>PLACA<br><b>").append(esc(dados.veiculoPlaca)).append(" ").append(esc(dados.veiculoUf)).append("</b></td>")
                .append("<td>CNPJ / CPF<br><b>").append(esc(fmtDoc(dados.transpCnpjCpf.replaceAll("[^0-9]", "")))).append("</b></td></tr>")
                .append("<tr><td colspan='2'>ENDEREÇO<br><b>").append(esc(dados.transpEndereco)).append("</b></td>")
                .append("<td>MUNICÍPIO<br><b>").append(esc(dados.transpMunicipio)).append("</b></td>")
                .append("<td>UF<br><b>").append(esc(dados.transpUf)).append("</b></td>")
                .append("<td>IE<br><b>").append(esc(dados.transpIe)).append("</b></td></tr>")
                .append("<tr><td>QTD<br><b>").append(dados.volumesQuantidade > 0 ? dados.volumesQuantidade : "").append("</b></td>")
                .append("<td>ESPÉCIE<br><b>").append(esc(dados.volumesEspecie)).append("</b></td>")
                .append("<td>MARCA<br><b>").append(esc(dados.volumesMarca)).append("</b></td>")
                .append("<td>PESO BRUTO<br><b>").append(dados.pesoBruto.signum() > 0 ? QTD.format(dados.pesoBruto) : "").append("</b></td>")
                .append("<td>PESO LÍQUIDO<br><b>").append(dados.pesoLiquido.signum() > 0 ? QTD.format(dados.pesoLiquido) : "").append("</b></td></tr>")
                .append("</table><br>");

        // Dados adicionais
        h.append(titulo("DADOS ADICIONAIS"));
        h.append("<table width='100%' cellpadding='4' cellspacing='0' border='1'><tr><td>")
                .append(esc(NfeFaturamentoNotaBuilder.observacaoCompleta(dados, pedidos)))
                .append(dados.observacaoFisco.trim().isEmpty() ? "" : "<br><i>Fisco:</i> " + esc(dados.observacaoFisco))
                .append("</td></tr></table>");
        h.append("<p align='center'><font color='#888888'>Gerado em ").append(LocalDate.now().format(DATA))
                .append(" — espelho sem valor fiscal</font></p>");
        h.append("</body></html>");
        return h.toString();
    }

    private static String titulo(String t) {
        return "<b><font size='2'>" + esc(t) + "</font></b>";
    }

    static String fmtDoc(String d) {
        if (d == null) return "";
        String n = d.replaceAll("[^0-9]", "");
        if (n.length() == 14) return n.replaceAll("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5");
        if (n.length() == 11) return n.replaceAll("(\\d{3})(\\d{3})(\\d{3})(\\d{2})", "$1.$2.$3-$4");
        return d;
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;");
    }
}
