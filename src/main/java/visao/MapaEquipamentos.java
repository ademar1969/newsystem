package visao;

import estoque.EquipamentoRepository;
import estoque.EquipamentoRepository.Unidade;

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.9.4 - MAPA DOS EQUIPAMENTOS (menu Controle de Equipamentos > Mapa).
 * Mostra no mapa (OpenStreetMap, gratuito) os clientes que estão com equipamentos (chopeiras, barris, cilindros...).
 * O endereço vem do Cadastro de Clientes; a coordenada é buscada UMA vez no OpenStreetMap (Nominatim) e guardada na
 * tabela cliente_geo (só busca de novo se o endereço mudar). Abre no navegador.
 *  Marcador vermelho = algum equipamento há mais de 30 dias; laranja = tem barril da fábrica (emprestado); azul = normal.
 */
public final class MapaEquipamentos {

    private static final String USER_AGENT = "NewSystem-MapaEquipamentos/1.0";
    private static final SimpleDateFormat DATA = new SimpleDateFormat("dd/MM/yyyy");

    private MapaEquipamentos() { }

    /** Um cliente no mapa. */
    private static final class Ponto {
        String chave, nome, endereco = "", cidade = "";
        /** 1.10.0: partes do endereco para a busca estruturada. */
        String rua = "", num = "", bairro = "", cid = "", uf = "", cep = "";
        double lat, lon;
        boolean achado, aproximado;
        final List<Unidade> unidades = new ArrayList<>();
    }

    public static void abrir(Component pai, String usuario) {
        Window dono = pai instanceof Window ? (Window) pai : SwingUtilities.getWindowAncestor(pai);
        JDialog d = new JDialog(dono, "Mapa dos equipamentos", Dialog.ModalityType.MODELESS);
        JLabel lbl = new JLabel("Lendo os clientes com equipamentos...");
        JProgressBar barra = new JProgressBar();
        barra.setIndeterminate(true);
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        p.add(lbl, BorderLayout.NORTH);
        p.add(barra);
        p.setPreferredSize(new Dimension(460, 90));
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(pai);
        d.setVisible(true);

        new SwingWorker<File, String>() {
            int semEndereco, naoAchados;

            @Override protected File doInBackground() throws Exception {
                List<Unidade> comCliente = new EquipamentoRepository(usuario).listar(null, EquipamentoRepository.EM_CLIENTE, null);
                Map<String, Ponto> pontos = new LinkedHashMap<>();
                for (Unidade u : comCliente) {
                    String chave = u.clienteId != null && !u.clienteId.trim().isEmpty() ? "ID:" + u.clienteId.trim() : "NOME:" + nv(u.clienteNome).toUpperCase();
                    Ponto pt = pontos.computeIfAbsent(chave, k -> { Ponto x = new Ponto(); x.chave = k; x.nome = nv(u.clienteNome); return x; });
                    pt.unidades.add(u);
                }
                try (Connection c = util.Conexao.getConexao()) {
                    estoque.TabelasEstoque.garantir(c);
                    int i = 0;
                    for (Ponto pt : pontos.values()) {
                        i++;
                        publish("Endereço " + i + " de " + pontos.size() + ": " + pt.nome);
                        enderecoDoCadastro(c, pt);
                        if (pt.endereco.isEmpty() && pt.cidade.isEmpty()) { semEndereco++; continue; }
                        localizar(c, pt);
                        if (!pt.achado) naoAchados++;
                    }
                }
                return gerarHtml(new ArrayList<>(pontos.values()), semEndereco, naoAchados);
            }

            @Override protected void process(List<String> msgs) { lbl.setText(msgs.get(msgs.size() - 1)); }

            @Override protected void done() {
                d.dispose();
                try {
                    File f = get();
                    Desktop.getDesktop().browse(f.toURI());
                } catch (Exception e) {
                    Throwable t = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(pai, "Não foi possível montar o mapa:\n" + t.getMessage(), "Mapa", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ 1.10.0: localizacao para a rota

    /** Endereco e coordenada de um ponto (cliente ou empresa). */
    public static final class Local {
        public String endereco = "", cidade = "", nome = "";
        public double lat, lon;
        public boolean achado, aproximado;
    }

    /**
     * Endereco do Cadastro de Clientes e coordenada (cache cliente_geo; se nao tiver, busca no OpenStreetMap,
     * no maximo 1 consulta por segundo). Mesma chave do Mapa dos equipamentos.
     */
    public static Local localCliente(Connection c, String clienteId, String clienteNome) throws Exception {
        estoque.TabelasEstoque.garantir(c);
        Ponto pt = new Ponto();
        pt.chave = clienteId != null && !clienteId.trim().isEmpty() ? "ID:" + clienteId.trim() : "NOME:" + nv(clienteNome).toUpperCase();
        pt.nome = nv(clienteNome);
        enderecoDoCadastro(c, pt);
        if (!pt.endereco.isEmpty() || !pt.cidade.isEmpty()) localizar(c, pt);
        return local(pt);
    }

    /** Endereco da empresa (tabela empresa) e coordenada - ponto de saida da rota. */
    public static Local localEmpresa(Connection c) throws Exception {
        estoque.TabelasEstoque.garantir(c);
        Ponto pt = new Ponto();
        pt.chave = "EMPRESA";
        boolean temCoordenada = false;
        // 1.12.0: a empresa emitente deste computador (se houver) e as coordenadas gravadas no cadastro de Empresas
        ManutencaoEmpresa.garantirColunas(c);
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM empresa ORDER BY "
                + "(REPLACE(REPLACE(REPLACE(cnpj,'.',''),'/',''),'-','') = ?) DESC, id LIMIT 1")) {
            ps.setString(1, fiscal.EmpresaCertificado.emitenteAtual()[0]);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                String la = col(rs, "latitude"), lo = col(rs, "longitude");
                if (!la.isEmpty() && !lo.isEmpty()) {
                    try {
                        pt.lat = Double.parseDouble(la);
                        pt.lon = Double.parseDouble(lo);
                        pt.achado = true;
                        temCoordenada = true;
                    } catch (NumberFormatException ignorado) { }
                }
                // 1.12.0: rua e numero das colunas logradouro + endereco (mesma regra do emitente)
                String[] ruaNum = fiscal.EmpresaCertificado.separarEndereco(col(rs, "logradouro"), col(rs, "endereco"));
                String rua = ruaNum[0];
                String num = ruaNum[1];
                String bairro = col(rs, "bairro");
                pt.cidade = col(rs, "cidade", "municipio");
                String uf = col(rs, "uf", "estado");
                String cep = col(rs, "cep");
                pt.nome = col(rs, "nome_fantasia", "razao_social", "nome");
                partes(pt, rua, num, bairro, pt.cidade, uf, cep);
                StringBuilder e = new StringBuilder();
                if (!rua.isEmpty()) e.append(rua).append(num.isEmpty() || rua.contains(num) ? "" : ", " + num);
                if (!bairro.isEmpty()) e.append(e.length() > 0 ? " - " : "").append(bairro);
                if (!pt.cidade.isEmpty()) e.append(e.length() > 0 ? ", " : "").append(pt.cidade).append(uf.isEmpty() ? "" : " - " + uf);
                if (!cep.isEmpty()) e.append(" (CEP ").append(cep).append(")");
                pt.endereco = e.toString();
                if (!uf.isEmpty()) pt.cidade = pt.cidade + " - " + uf;
            }
        } catch (Exception ignorado) { }
        if (!temCoordenada && (!pt.endereco.isEmpty() || !pt.cidade.isEmpty())) localizar(c, pt);
        return local(pt);
    }

    private static Local local(Ponto pt) {
        Local l = new Local();
        l.nome = nv(pt.nome);
        l.endereco = pt.endereco;
        l.cidade = pt.cidade;
        l.lat = pt.lat;
        l.lon = pt.lon;
        l.achado = pt.achado;
        l.aproximado = pt.aproximado;
        return l;
    }

    // ------------------------------------------------------------------ endereço e coordenadas

    /** Endereço do Cadastro de Clientes (tabela cadastro): pelo código; se não tiver, pelo nome. */
    private static void enderecoDoCadastro(Connection c, Ponto pt) {
        String sql = pt.chave.startsWith("ID:") ? "SELECT * FROM cadastro WHERE id = ?" : "SELECT * FROM cadastro WHERE UPPER(nome) = ? LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, pt.chave.substring(pt.chave.indexOf(':') + 1));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return;
                String rua = col(rs, "endereco", "logradouro");
                String num = col(rs, "numero", "num");
                String bairro = col(rs, "bairro");
                pt.cidade = col(rs, "cidade", "municipio");
                String uf = col(rs, "estado", "uf");
                String cep = col(rs, "cep");
                partes(pt, rua, num, bairro, pt.cidade, uf, cep);
                StringBuilder e = new StringBuilder();
                if (!rua.isEmpty()) e.append(rua).append(num.isEmpty() || rua.contains(num) ? "" : ", " + num);
                if (!bairro.isEmpty()) e.append(e.length() > 0 ? " - " : "").append(bairro);
                if (!pt.cidade.isEmpty()) e.append(e.length() > 0 ? ", " : "").append(pt.cidade).append(uf.isEmpty() ? "" : " - " + uf);
                if (!cep.isEmpty()) e.append(" (CEP ").append(cep).append(")");
                pt.endereco = e.toString();
                if (!uf.isEmpty()) pt.cidade = pt.cidade + " - " + uf;
            }
        } catch (Exception ignorado) { }
    }

    /** 1.10.0: separa rua e numero ("RUA X, 100" -> "RUA X" / "100") e guarda as partes. */
    private static void partes(Ponto pt, String rua, String num, String bairro, String cidade, String uf, String cep) {
        String r = nv(rua), n = nv(num);
        if (n.isEmpty()) {
            // numero = o que vem depois da ultima virgula ("RUA 7 DE SETEMBRO, Nº 45") ou o numero no fim ("AV X 3900")
            Matcher m = Pattern.compile("^(.*),\\s*(?:N[º°O.]?\\s*)?(\\d+[A-Z]?)\\b.*$", Pattern.CASE_INSENSITIVE).matcher(r);
            Matcher fim = Pattern.compile("^(.*\\D)\\s+(?:N[º°O.]?\\s*)?(\\d+[A-Z]?)$", Pattern.CASE_INSENSITIVE).matcher(r);
            if (m.matches()) { r = m.group(1).trim(); n = m.group(2); }
            else if (fim.matches()) { r = fim.group(1).trim(); n = fim.group(2); }
        }
        pt.rua = r;
        pt.num = n;
        pt.bairro = nv(bairro);
        pt.cid = nv(cidade);
        pt.uf = nv(uf);
        pt.cep = nv(cep).replaceAll("[^0-9]", "");
    }

    /** Versao da busca: muda quando a busca melhora, para refazer as posicoes aproximadas antigas. */
    private static final String VERSAO_GEO = "v2|";

    /** Coordenada: do cache (cliente_geo) ou buscada na internet (rua e numero, rua, CEP, cidade). */
    private static void localizar(Connection c, Ponto pt) throws Exception {
        String chaveEnd = corta(VERSAO_GEO + pt.endereco, 300);
        try (PreparedStatement ps = c.prepareStatement("SELECT endereco, lat, lon, encontrado FROM cliente_geo WHERE cliente_chave = ?")) {
            ps.setString(1, corta(pt.chave, 120));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && chaveEnd.equals(rs.getString(1))) {
                    pt.achado = rs.getObject(2) != null;
                    pt.aproximado = pt.achado && !rs.getBoolean(4);
                    pt.lat = rs.getDouble(2);
                    pt.lon = rs.getDouble(3);
                    return;
                }
            }
        }
        double[] r = buscarCoordenada(pt);
        if (r != null) { pt.lat = r[0]; pt.lon = r[1]; pt.achado = true; pt.aproximado = r[2] > 0; }
        try (PreparedStatement ps = c.prepareStatement(
                "REPLACE INTO cliente_geo (cliente_chave, endereco, lat, lon, encontrado, data) VALUES (?,?,?,?,?,NOW())")) {
            ps.setString(1, corta(pt.chave, 120));
            ps.setString(2, chaveEnd);
            if (r != null) { ps.setDouble(3, r[0]); ps.setDouble(4, r[1]); } else { ps.setNull(3, Types.DOUBLE); ps.setNull(4, Types.DOUBLE); }
            ps.setBoolean(5, r != null && r[2] == 0);
            ps.executeUpdate();
        }
    }

    /**
     * {lat, lon, aproximado(0/1)} ou null. Ordem: rua + numero (busca por partes), so a rua, o CEP (BrasilAPI),
     * o endereco em texto, e por ultimo a cidade (aproximado).
     */
    private static double[] buscarCoordenada(Ponto pt) throws Exception {
        String cidade = pt.cid.isEmpty() ? pt.cidade.replaceAll("\\s*-\\s*[A-Z]{2}$", "") : pt.cid;
        double[] r;
        if (!pt.rua.isEmpty() && !cidade.isEmpty()) {
            if (!pt.num.isEmpty() && (r = nominatimPartes(pt.num + " " + pt.rua, cidade, pt.uf, pt.cep)) != null) return exato(r);
            if ((r = nominatimPartes(pt.rua, cidade, pt.uf, "")) != null) return exato(r);
        }
        if (pt.cep.length() == 8 && (r = cepBrasilApi(pt.cep)) != null) return exato(r);
        if ((r = geocodificar(semCep(pt.endereco).replaceAll("\\s+-\\s+[^,]*,", ","))) != null) return exato(r);
        if (!cidade.isEmpty() && (r = geocodificar(cidade + (pt.uf.isEmpty() ? "" : " - " + pt.uf))) != null) return new double[]{r[0], r[1], 1};
        return null;
    }

    private static double[] exato(double[] r) { return new double[]{r[0], r[1], 0}; }

    /** Nominatim com os campos separados (bem mais certeiro que o texto inteiro). */
    private static double[] nominatimPartes(String rua, String cidade, String uf, String cep) throws Exception {
        StringBuilder q = new StringBuilder("street=").append(URLEncoder.encode(rua, "UTF-8"))
                .append("&city=").append(URLEncoder.encode(cidade, "UTF-8"));
        if (!uf.isEmpty()) q.append("&state=").append(URLEncoder.encode(uf, "UTF-8"));
        if (!cep.isEmpty()) q.append("&postalcode=").append(URLEncoder.encode(cep.length() == 8 ? cep.substring(0, 5) + "-" + cep.substring(5) : cep, "UTF-8"));
        q.append("&country=Brasil");
        double[] r = nominatim(q.toString());
        if (r == null && !cep.isEmpty()) return nominatimPartes(rua, cidade, uf, ""); // CEP as vezes atrapalha
        return r;
    }

    /** BrasilAPI CEP v2: alguns CEPs trazem a coordenada. */
    private static double[] cepBrasilApi(String cep) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL("https://brasilapi.com.br/api/cep/v2/" + cep).openConnection();
            h.setRequestProperty("User-Agent", USER_AGENT);
            h.setConnectTimeout(8000);
            h.setReadTimeout(12000);
            if (h.getResponseCode() != 200) return null;
            String json;
            try (InputStream in = h.getInputStream()) { json = new String(lerTudo(in), StandardCharsets.UTF_8); }
            Matcher la = Pattern.compile("\"latitude\"\\s*:\\s*\"?([-0-9.]+)").matcher(json);
            Matcher lo = Pattern.compile("\"longitude\"\\s*:\\s*\"?([-0-9.]+)").matcher(json);
            if (la.find() && lo.find()) {
                double a = Double.parseDouble(la.group(1)), b = Double.parseDouble(lo.group(1));
                if (a != 0 && b != 0) return new double[]{a, b};
            }
        } catch (Exception ignorado) { }
        return null;
    }

    /** 1.10.0: coordenada de um endereco digitado (tela do cliente, ao buscar o CEP). {lat, lon, aproximado} ou null. */
    public static double[] coordenadaEndereco(String rua, String bairro, String cidade, String uf, String cep) {
        try {
            Ponto pt = new Ponto();
            partes(pt, rua, "", bairro, cidade, uf, cep);
            pt.cidade = nv(cidade);
            pt.endereco = nv(rua) + (nv(cidade).isEmpty() ? "" : ", " + nv(cidade) + (nv(uf).isEmpty() ? "" : " - " + nv(uf)));
            return buscarCoordenada(pt);
        } catch (Exception e) {
            return null;
        }
    }

    private static long ultimaConsulta = 0;

    /** Nominatim (OpenStreetMap): no máximo 1 consulta por segundo (regra de uso deles). {lat, lon} ou null. */
    private static double[] geocodificar(String endereco) throws Exception {
        if (endereco == null || endereco.trim().isEmpty()) return null;
        return nominatim("q=" + URLEncoder.encode(endereco + ", Brasil", "UTF-8"));
    }

    /** Uma consulta ao Nominatim (parametros ja codificados). */
    private static synchronized double[] nominatim(String parametros) throws Exception {
        long espera = 1100 - (System.currentTimeMillis() - ultimaConsulta);
        if (espera > 0) Thread.sleep(espera);
        ultimaConsulta = System.currentTimeMillis();
        URL url = new URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=br&" + parametros);
        HttpURLConnection h = (HttpURLConnection) url.openConnection();
        h.setRequestProperty("User-Agent", USER_AGENT);
        h.setRequestProperty("Accept-Language", "pt-BR");
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        if (h.getResponseCode() != 200) return null;
        String json;
        try (InputStream in = h.getInputStream()) { json = new String(lerTudo(in), StandardCharsets.UTF_8); }
        Matcher mLat = Pattern.compile("\"lat\"\\s*:\\s*\"([-0-9.]+)\"").matcher(json);
        Matcher mLon = Pattern.compile("\"lon\"\\s*:\\s*\"([-0-9.]+)\"").matcher(json);
        if (mLat.find() && mLon.find()) return new double[]{Double.parseDouble(mLat.group(1)), Double.parseDouble(mLon.group(1))};
        return null;
    }

    // ------------------------------------------------------------------ página do mapa

    private static File gerarHtml(List<Ponto> pontos, int semEndereco, int naoAchados) throws IOException {
        StringBuilder js = new StringBuilder();
        StringBuilder lista = new StringBuilder();
        int noMapa = 0;
        for (Ponto pt : pontos) {
            long maxDias = 0;
            boolean temEmprestado = false;
            StringBuilder eq = new StringBuilder();
            for (Unidade u : pt.unidades) {
                long dias = u.dataSaida == null ? 0 : TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - u.dataSaida.getTime());
                maxDias = Math.max(maxDias, dias);
                temEmprestado |= u.emprestado();
                eq.append("<li>").append(h(nv(u.descricao).isEmpty() ? "Controle " + u.controle : u.descricao))
                        .append(" - <b>").append(h(u.identificacao)).append("</b>")
                        .append(u.placaAtivo == null || u.placaAtivo.isEmpty() ? "" : " (placa " + h(u.placaAtivo) + ")")
                        .append(u.emprestado() ? " <i>[da fábrica " + h(u.proprietario) + "]</i>" : "")
                        .append(" - ").append(dias).append(" dia(s)").append(u.dataSaida == null ? "" : " desde " + DATA.format(u.dataSaida))
                        .append("</li>");
            }
            String cor = maxDias > 30 ? "#c62828" : temEmprestado ? "#ef6c00" : "#1565c0";
            String popup = "<b>" + h(pt.nome) + "</b><br>" + h(pt.endereco) + (pt.aproximado ? "<br><i>(posição aproximada: só a cidade)</i>" : "")
                    + "<br><b>" + pt.unidades.size() + " equipamento(s):</b><ul style='margin:4px 0 0 16px;padding:0'>" + eq + "</ul>";
            lista.append("<tr><td>").append(h(pt.nome)).append("</td><td>").append(pt.unidades.size()).append("</td><td>").append(maxDias)
                    .append("</td><td>").append(pt.achado ? (pt.aproximado ? "aproximado (cidade)" : "no mapa") : "<b style='color:#c62828'>endereço não achado</b>")
                    .append("</td><td>").append(h(pt.endereco)).append("</td></tr>");
            if (!pt.achado) continue;
            noMapa++;
            js.append("add(").append(pt.lat).append(',').append(pt.lon).append(",'").append(cor).append("',")
                    .append(jsStr(popup)).append(",").append(pt.unidades.size()).append(");\n");
        }
        String html = "<!doctype html><html lang='pt-BR'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<title>Mapa dos equipamentos</title>"
                + "<link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'>"
                + "<script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script>"
                + "<style>body{margin:0;font-family:Segoe UI,Arial,sans-serif}#topo{padding:8px 12px;background:#0a2a4a;color:#fff}"
                + "#mapa{height:70vh}table{border-collapse:collapse;width:100%;font-size:13px}td,th{border-bottom:1px solid #ddd;padding:4px 8px;text-align:left}"
                + ".leg span{display:inline-block;width:12px;height:12px;border-radius:50%;margin:0 4px 0 12px;vertical-align:middle}</style></head><body>"
                + "<div id='topo'><b>Mapa dos equipamentos</b> - " + pontos.size() + " cliente(s) com equipamento, " + noMapa + " no mapa"
                + (semEndereco > 0 ? ", " + semEndereco + " sem endereço no cadastro" : "") + (naoAchados > 0 ? ", " + naoAchados + " endereço(s) não achado(s)" : "")
                + "<span class='leg'><span style='background:#1565c0'></span>normal<span style='background:#ef6c00'></span>com barril da fábrica"
                + "<span style='background:#c62828'></span>mais de 30 dias</span>  <small>(gerado em " + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new java.util.Date()) + ")</small></div>"
                + "<div id='mapa'></div><div style='padding:8px 12px'><table><tr><th>Cliente</th><th>Equip.</th><th>Dias (maior)</th><th>Mapa</th><th>Endereço</th></tr>"
                + lista + "</table></div><script>"
                + "var m=L.map('mapa');" + JS_CAMADA
                + "var b=[];function add(la,lo,cor,txt,n){var c=L.circleMarker([la,lo],{radius:Math.min(18,8+n*2),color:cor,fillColor:cor,fillOpacity:.75,weight:2}).addTo(m);"
                + "c.bindPopup(txt);c.bindTooltip(n+' equip.');b.push([la,lo]);}\n" + js
                + "if(b.length){m.fitBounds(b,{padding:[30,30],maxZoom:15});}else{m.setView([-22.9,-47.06],11);}</script></body></html>";
        File f = File.createTempFile("mapa_equipamentos_", ".html");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) { w.write(html); }
        f.deleteOnExit();
        return f;
    }

    /**
     * 1.10.0: camada de ruas do mapa. O servidor do OpenStreetMap bloqueia ("Access blocked") pagina aberta do
     * computador e o CARTO pede chave paga; usa o Esri (ruas) e, se falhar, o Esri topografico.
     */
    public static final String JS_CAMADA =
            "var base=L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}',"
                    + "{maxZoom:19,attribution:'Mapa &copy; Esri, dados OpenStreetMap e outros'}).addTo(m);"
                    + "var erros=0;base.on('tileerror',function(){if(++erros==6){m.removeLayer(base);"
                    + "L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/{z}/{y}/{x}',"
                    + "{maxZoom:19,attribution:'Mapa &copy; Esri'}).addTo(m);}});";

    // ------------------------------------------------------------------ utilidades

    private static String col(ResultSet rs, String... nomes) {
        for (String n : nomes) {
            try { String s = rs.getString(n); if (s != null && !s.trim().isEmpty()) return s.trim(); } catch (Exception ignorado) { }
        }
        return "";
    }

    private static String semCep(String e) { return e.replaceAll("\\s*\\(CEP [^)]*\\)", ""); }
    private static String nv(String s) { return s == null ? "" : s.trim(); }
    private static String corta(String s, int n) { return s == null ? null : s.length() <= n ? s : s.substring(0, n); }
    private static String h(String s) { return nv(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;"); }

    private static String jsStr(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ") + "'";
    }

    private static byte[] lerTudo(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }
}
