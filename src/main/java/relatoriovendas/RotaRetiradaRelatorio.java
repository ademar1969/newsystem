package relatoriovendas;

import estoque.DatasEquipamento;
import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;
import estoque.RotaRetirada;
import visao.MapaEquipamentos;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.*;

/**
 * 1.10.0: Relatorio de RETIRADA (ou entrega) dos equipamentos com a ROTA pelas coordenadas dos clientes.
 * Sai da empresa, vai sempre ao cliente mais proximo e melhora a ordem (sem trechos cruzados).
 * Coordenadas: as mesmas do Mapa dos equipamentos (OpenStreetMap, guardadas em cliente_geo).
 */
public class RotaRetiradaRelatorio {

    public enum Tipo {
        RETIRADA("Retirada"), ENTREGA("Entrega"), EVENTO("Evento");
        public final String nome;
        Tipo(String n) { nome = n; }
    }

    public static class Filtro {
        public LocalDate ini = LocalDate.now(), fim = LocalDate.now();
        public Tipo tipo = Tipo.RETIRADA;
        public boolean atrasadas = true, voltar = true, analitico;
    }

    /** Um cliente (parada) da rota. */
    public static class Parada {
        public String clienteId = "", clienteNome = "";
        public MapaEquipamentos.Local local;
        public final List<Unidade> unidades = new ArrayList<>();
        public LocalDate data;
        public boolean atrasada;
        public double trecho, acumulado;

        public String rotulo() {
            String nome = clienteNome == null ? "" : clienteNome.trim();
            return clienteId.isEmpty() ? nome : clienteId + " - " + nome;
        }
    }

    public static class Resultado {
        public RelatorioTabela tabela;
        public MapaEquipamentos.Local empresa;
        public String nomeEmpresa = "EMPRESA";
        public final List<Parada> rota = new ArrayList<>(), semLocal = new ArrayList<>();
        public boolean voltar;
        public double total, volta;
        public Filtro filtro;
    }

    /** Data da unidade conforme o tipo da rota. */
    static LocalDate dataDe(Unidade u, Tipo t) {
        java.sql.Date d = t == Tipo.ENTREGA ? u.dataEntrega : t == Tipo.EVENTO ? u.dataEvento : u.dataRetirada;
        return d == null ? null : d.toLocalDate();
    }

    /** Com banco: unidades com cliente na data, coordenadas e rota. Lento so na 1a vez de cada endereco (OpenStreetMap). */
    public Resultado gerar(Filtro f, String usuario) throws Exception {
        List<Unidade> comCliente = new EquipamentoRepository(usuario).listar(null, EquipamentoRepository.EM_CLIENTE, null);
        Map<String, Parada> porCliente = agrupar(f, comCliente);
        MapaEquipamentos.Local emp = null;
        String nomeEmp = "EMPRESA";
        try (Connection c = util.Conexao.getConexao()) {
            try {
                emp = MapaEquipamentos.localEmpresa(c);
            } catch (Exception e) {
                System.err.println("[Rota] Empresa sem coordenada: " + e.getMessage());
            }
            for (Parada p : porCliente.values()) {
                try {
                    p.local = MapaEquipamentos.localCliente(c, p.clienteId, p.clienteNome);
                } catch (Exception e) {
                    System.err.println("[Rota] " + p.rotulo() + ": " + e.getMessage());
                }
            }
        }
        if (emp != null && !emp.nome.isEmpty()) nomeEmp = emp.nome;
        return montar(f, emp, nomeEmp, new ArrayList<>(porCliente.values()));
    }

    /** Unidades do periodo (e atrasadas, se pedir) agrupadas por cliente. */
    static Map<String, Parada> agrupar(Filtro f, List<Unidade> comCliente) {
        Map<String, Parada> porCliente = new LinkedHashMap<>();
        for (Unidade u : comCliente) {
            if (!u.comCliente()) continue;
            LocalDate d = dataDe(u, f.tipo);
            if (d == null || d.isAfter(f.fim)) continue;
            boolean atrasada = d.isBefore(f.ini);
            if (atrasada && !(f.atrasadas && f.tipo == Tipo.RETIRADA)) continue;
            String id = u.clienteId == null ? "" : u.clienteId.trim();
            String chave = !id.isEmpty() ? "ID:" + id : "NOME:" + (u.clienteNome == null ? "" : u.clienteNome.trim().toUpperCase(Locale.ROOT));
            Parada p = porCliente.computeIfAbsent(chave, k -> {
                Parada x = new Parada();
                x.clienteId = id;
                x.clienteNome = u.clienteNome == null ? "" : u.clienteNome.trim();
                return x;
            });
            p.unidades.add(u);
            if (p.data == null || d.isBefore(p.data)) p.data = d;
            p.atrasada |= atrasada;
        }
        return porCliente;
    }

    /** Sem banco: ordena e monta a tabela (testavel). */
    public static Resultado montar(Filtro f, MapaEquipamentos.Local empresa, String nomeEmpresa, List<Parada> paradas) {
        Resultado res = new Resultado();
        res.filtro = f;
        res.empresa = empresa != null && empresa.achado ? empresa : null;
        res.nomeEmpresa = nomeEmpresa;
        res.voltar = f.voltar && res.empresa != null;
        List<RotaRetirada.Ponto<Parada>> pontos = new ArrayList<>();
        for (Parada p : paradas) {
            if (p.local != null && p.local.achado) pontos.add(new RotaRetirada.Ponto<>(p.local.lat, p.local.lon, p));
            else res.semLocal.add(p);
        }
        RotaRetirada.Ponto<Object> origem = res.empresa == null ? null : new RotaRetirada.Ponto<>(res.empresa.lat, res.empresa.lon, null);
        List<RotaRetirada.Ponto<Parada>> ordem = RotaRetirada.ordenar(origem, pontos, res.voltar);
        double acum = 0;
        RotaRetirada.Ponto<?> ant = origem;
        for (RotaRetirada.Ponto<Parada> pt : ordem) {
            Parada p = pt.dado;
            p.trecho = ant == null ? 0 : RotaRetirada.km(ant.lat, ant.lon, pt.lat, pt.lon);
            acum += p.trecho;
            p.acumulado = acum;
            res.rota.add(p);
            ant = pt;
        }
        if (res.voltar && ant != null) res.volta = RotaRetirada.km(ant.lat, ant.lon, origem.lat, origem.lon);
        res.total = acum + res.volta;
        res.semLocal.sort(Comparator.comparing(Parada::rotulo));
        res.tabela = tabela(f, res);
        return res;
    }

    private static String km(double v) { return String.format(new Locale("pt", "BR"), "%.1f", v); }

    private static RelatorioTabela tabela(Filtro f, Resultado res) {
        RelatorioTabela r = new RelatorioTabela();
        String nome = f.tipo.nome.toUpperCase(Locale.ROOT);
        r.titulo = "ROTA DE " + nome + " DE EQUIPAMENTOS";
        r.subtitulo = (f.analitico ? "Analítico (cada equipamento)" : "Sintético (uma linha por cliente)")
                + " - ordem pelas coordenadas, saindo da empresa";
        r.filtros.add("Período (" + f.tipo.nome.toLowerCase(Locale.ROOT) + "): " + DatasEquipamento.fmt(f.ini) + " a " + DatasEquipamento.fmt(f.fim)
                + (f.tipo == Tipo.RETIRADA && f.atrasadas ? "  + retiradas atrasadas (ainda com o cliente)" : ""));
        r.coluna("Parada / cliente / endereço", 46, false)
                .coluna("Equip.", 8, true)
                .coluna(f.tipo.nome, 13, true)
                .coluna("Trecho (km)", 11, true)
                .coluna("Acumulado (km)", 12, true);
        int equip = 0;
        if (res.empresa != null) {
            r.grupo("SAÍDA: " + res.nomeEmpresa + "  -  " + res.empresa.endereco + (res.empresa.aproximado ? "  (posição aproximada: cidade)" : ""));
        } else {
            r.grupo("SAÍDA: endereço da empresa não localizado no mapa - a rota começa pelo primeiro cliente");
        }
        int n = 0;
        for (Parada p : res.rota) {
            n++;
            equip += p.unidades.size();
            escreverParada(r, f, p, n + ". ", km(p.trecho), km(p.acumulado));
        }
        if (res.voltar && !res.rota.isEmpty()) {
            r.linha(RelatorioTabela.Tipo.NORMAL, "   Volta para a empresa", "", "", km(res.volta), km(res.total));
        }
        if (!res.semLocal.isEmpty()) {
            r.grupo("SEM LOCALIZAÇÃO NO MAPA (confira o endereço no Cadastro de Clientes) - incluir na rota manualmente");
            for (Parada p : res.semLocal) {
                equip += p.unidades.size();
                escreverParada(r, f, p, "?  ", "", "");
            }
        }
        int paradas = res.rota.size() + res.semLocal.size();
        r.linha(RelatorioTabela.Tipo.TOTAL, paradas == 0 ? "Nenhum equipamento com " + f.tipo.nome.toLowerCase(Locale.ROOT) + " marcada no período"
                        : "TOTAL: " + paradas + " cliente" + (paradas == 1 ? "" : "s") + " (paradas)",
                String.valueOf(equip), "", "", res.rota.isEmpty() ? "" : km(res.total));

        r.resumo.add(new String[]{"Paradas (clientes)", String.valueOf(paradas)});
        r.resumo.add(new String[]{"Equipamentos a " + (f.tipo == Tipo.ENTREGA ? "entregar" : f.tipo == Tipo.EVENTO ? "atender" : "retirar"), String.valueOf(equip)});
        if (!res.semLocal.isEmpty()) r.resumo.add(new String[]{"Sem localização no mapa", String.valueOf(res.semLocal.size())});
        if (!res.rota.isEmpty()) r.resumo.add(new String[]{"Distância da rota (linha reta)" + (res.voltar ? ", com a volta" : ""), km(res.total) + " km"});
        r.notas.add("Ordem da rota: sai da empresa, vai sempre ao cliente mais próximo e depois desfaz os trechos que se cruzam. "
                + "As distâncias são em linha reta entre as coordenadas (pela rua é mais). Coordenadas do OpenStreetMap, as mesmas do Mapa dos equipamentos.");
        if (f.tipo == Tipo.RETIRADA) r.notas.add("Retirada atrasada (data já passou e o equipamento ainda está com o cliente) sai em vermelho.");
        return r;
    }

    private static void escreverParada(RelatorioTabela r, Filtro f, Parada p, String prefixo, String trecho, String acum) {
        RelatorioTabela.Linha l = r.linha(RelatorioTabela.Tipo.NORMAL, prefixo + p.rotulo() + (p.atrasada ? "   (ATRASADA)" : ""),
                String.valueOf(p.unidades.size()), DatasEquipamento.fmt(p.data), trecho, acum);
        l.alerta = p.atrasada;
        l.chave = p.clienteId;
        String end = p.local == null || p.local.endereco.isEmpty() ? "(sem endereço no cadastro)" : p.local.endereco
                + (p.local.aproximado ? "  (no mapa só a cidade)" : "");
        RelatorioTabela.Linha le = r.linha(RelatorioTabela.Tipo.NORMAL, "      " + end, "", "", "", "");
        le.chave = p.clienteId;
        if (f.analitico) {
            for (Unidade u : p.unidades) {
                RelatorioTabela.Linha lu = r.linha(RelatorioTabela.Tipo.NORMAL, "         " + u.identificacao + "  " + (u.descricao == null ? "" : u.descricao.trim())
                                + (u.dataEvento == null ? "" : "  - evento " + DatasEquipamento.fmt(u.dataEvento)),
                        "1", DatasEquipamento.fmt(dataDe(u, f.tipo)), "", "");
                lu.chave = p.clienteId;
            }
        } else {
            Map<String, List<String>> porProduto = new TreeMap<>();
            for (Unidade u : p.unidades) porProduto.computeIfAbsent(u.descricao == null ? "" : u.descricao.trim(), k -> new ArrayList<>()).add(u.identificacao);
            for (Map.Entry<String, List<String>> e : porProduto.entrySet()) {
                RelatorioTabela.Linha lu = r.linha(RelatorioTabela.Tipo.NORMAL, "         " + e.getKey() + "  (" + String.join(", ", e.getValue()) + ")",
                        String.valueOf(e.getValue().size()), "", "", "");
                lu.chave = p.clienteId;
            }
        }
    }

    // ------------------------------------------------------------------ mapa da rota

    /** Pagina HTML (OpenStreetMap) com as paradas numeradas, a linha da rota e links do Google Maps por trecho. */
    public static File mapaHtml(Resultado res) throws Exception {
        StringBuilder js = new StringBuilder(), lista = new StringBuilder();
        List<double[]> caminho = new ArrayList<>();
        if (res.empresa != null) {
            caminho.add(new double[]{res.empresa.lat, res.empresa.lon});
            js.append("mk(").append(res.empresa.lat).append(',').append(res.empresa.lon).append(",'E','#0a2a4a',")
                    .append(js("<b>SAÍDA: " + h(res.nomeEmpresa) + "</b><br>" + h(res.empresa.endereco))).append(");\n");
        }
        int n = 0;
        for (Parada p : res.rota) {
            n++;
            caminho.add(new double[]{p.local.lat, p.local.lon});
            StringBuilder eq = new StringBuilder();
            for (Unidade u : p.unidades) eq.append("<li>").append(h(u.identificacao)).append(" - ").append(h(u.descricao)).append("</li>");
            String cor = p.atrasada ? "#c62828" : "#1565c0";
            js.append("mk(").append(p.local.lat).append(',').append(p.local.lon).append(",'").append(n).append("','").append(cor).append("',")
                    .append(js("<b>" + n + ". " + h(p.rotulo()) + "</b><br>" + h(p.local.endereco) + "<br>" + res.filtro.tipo.nome + ": "
                            + DatasEquipamento.fmt(p.data) + (p.atrasada ? " <b style='color:#c62828'>(ATRASADA)</b>" : "")
                            + "<ul style='margin:4px 0 0 16px;padding:0'>" + eq + "</ul>")).append(");\n");
            lista.append("<tr><td><b>").append(n).append("</b></td><td>").append(h(p.rotulo())).append(p.atrasada ? " <b style='color:#c62828'>(atrasada)</b>" : "")
                    .append("</td><td>").append(p.unidades.size()).append("</td><td>").append(h(p.local.endereco))
                    .append("</td><td>").append(km(p.trecho)).append("</td><td>").append(km(p.acumulado)).append("</td></tr>");
        }
        if (res.voltar && res.empresa != null) caminho.add(new double[]{res.empresa.lat, res.empresa.lon});
        for (Parada p : res.semLocal) {
            lista.append("<tr style='color:#c62828'><td>?</td><td>").append(h(p.rotulo())).append("</td><td>").append(p.unidades.size())
                    .append("</td><td colspan=3>sem localização - confira o endereço no cadastro</td></tr>");
        }
        StringBuilder linha = new StringBuilder("[");
        for (double[] c : caminho) linha.append(linha.length() > 1 ? "," : "").append('[').append(c[0]).append(',').append(c[1]).append(']');
        linha.append(']');
        // Google Maps: ate 10 pontos por link (trechos encadeados)
        StringBuilder links = new StringBuilder();
        int parte = 0;
        for (int i = 0; i < caminho.size() - 1; i += 9) {
            StringBuilder u = new StringBuilder("https://www.google.com/maps/dir/");
            for (int k = i; k <= Math.min(i + 9, caminho.size() - 1); k++) {
                u.append(caminho.get(k)[0]).append(',').append(caminho.get(k)[1]).append('/');
            }
            parte++;
            links.append("<a target='_blank' href='").append(u).append("'>Abrir no Google Maps - trecho ").append(parte).append("</a> &nbsp; ");
        }
        String titulo = "Rota de " + res.filtro.tipo.nome.toLowerCase(Locale.ROOT) + " - " + DatasEquipamento.fmt(res.filtro.ini)
                + (res.filtro.fim.equals(res.filtro.ini) ? "" : " a " + DatasEquipamento.fmt(res.filtro.fim));
        String html = "<!doctype html><html lang='pt-BR'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<title>" + h(titulo) + "</title>"
                + "<link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'>"
                + "<script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script>"
                + "<style>body{margin:0;font-family:Segoe UI,Arial,sans-serif}#topo{padding:8px 12px;background:#0a2a4a;color:#fff}#topo a{color:#ffd54f}"
                + "#mapa{height:68vh}table{border-collapse:collapse;width:100%;font-size:13px}td,th{border-bottom:1px solid #ddd;padding:4px 8px;text-align:left}"
                + ".num{background:#1565c0;color:#fff;border-radius:50%;width:26px;height:26px;line-height:26px;text-align:center;font-weight:bold;border:2px solid #fff;box-shadow:0 0 3px #000}</style></head><body>"
                + "<div id='topo'><b>" + h(titulo) + "</b> - " + res.rota.size() + " parada(s) no mapa"
                + (res.semLocal.isEmpty() ? "" : ", " + res.semLocal.size() + " sem localização")
                + (res.rota.isEmpty() ? "" : " - " + km(res.total) + " km em linha reta" + (res.voltar ? " (com a volta)" : ""))
                + "<br>" + links + " <small>(gerado em " + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date()) + ")</small></div>"
                + "<div id='mapa'></div><div style='padding:8px 12px'><table><tr><th>#</th><th>Cliente</th><th>Equip.</th><th>Endereço</th><th>Trecho km</th><th>Acum. km</th></tr>"
                + lista + "</table></div><script>"
                + "var m=L.map('mapa');" + MapaEquipamentos.JS_CAMADA
                + "var b=[];function mk(la,lo,t,cor,txt){var i=L.divIcon({className:'',html:\"<div class='num' style='background:\"+cor+\"'>\"+t+\"</div>\",iconSize:[30,30],iconAnchor:[15,15]});"
                + "L.marker([la,lo],{icon:i}).addTo(m).bindPopup(txt);b.push([la,lo]);}\n" + js
                + "var rota=" + linha + ";if(rota.length>1)L.polyline(rota,{color:'#e65100',weight:4,opacity:.8}).addTo(m);"
                + "if(b.length){m.fitBounds(b,{padding:[30,30],maxZoom:15});}else{m.setView([-22.9,-47.06],11);}</script></body></html>";
        File f = File.createTempFile("rota_equipamentos_", ".html");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) { w.write(html); }
        f.deleteOnExit();
        return f;
    }

    private static String h(String s) {
        return (s == null ? "" : s.trim()).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;");
    }

    private static String js(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ") + "'";
    }
}
